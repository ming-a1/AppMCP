package com.miao.appmcp.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import java.io.File
import java.util.concurrent.Executors

/**
 * 应用仓库：扫描设备上全部应用并统计“完整大小”。
 *
 * 大小口径（与系统“应用信息”页一致）：
 *  - APK 本体：getCodePath() 的文件大小（支持 split APK 时按宿主 APK 计，误差见 README）
 *  - 数据 + 缓存：仅用户应用能直接遍历 getDataDir() 统计；
 *    系统应用数据目录无读取权限，按 0 记并标注 isSystemApp。
 */
class AppRepository(private val context: Context) {

    private val scanExecutor = Executors.newSingleThreadExecutor()

    /** 后台扫描全部应用；回调在扫描线程执行。 */
    fun scanAsync(onResult: (List<AppInfo>) -> Unit) {
        scanExecutor.execute { onResult(scan()) }
    }

    fun scan(): List<AppInfo> {
        val pm = context.packageManager
        val packages = pm.getInstalledPackages(PackageManager.GET_META_DATA)
        val stats = mutableMapOf<String, AppUsage>()
        val result = ArrayList<AppInfo>(packages.size)

        for (pkg in packages) {
            val app = pkg.applicationInfo ?: continue
            val usage = computeUsage(app)
            stats[app.packageName] = usage
            result += app.toAppInfo(pkg, usage)
        }
        result.sortByDescending { it.totalSizeBytes }
        return result
    }

    /** 按包名取单个应用详情（MCP 工具 app_detail 用）。 */
    fun findByPackage(packageName: String): AppInfo? {
        val pm = context.packageManager
        return try {
            val pkg = pm.getPackageInfo(packageName, PackageManager.GET_META_DATA)
            val app = pkg.applicationInfo ?: return null
            app.toAppInfo(pkg, computeUsage(app))
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    fun overview(apps: List<AppInfo>, topN: Int = 15): StorageOverview {
        val userApps = apps.filterNot { it.isSystemApp }
        val top = apps.filter { it.totalSizeBytes > 0 }
            .sortedByDescending { it.totalSizeBytes }
            .take(topN)
            .map { SizeRank(it.packageName, it.appName, it.totalSizeBytes) }
        return StorageOverview(
            totalApps = apps.size,
            userApps = userApps.size,
            systemApps = apps.size - userApps.size,
            totalApkBytes = apps.sumOf { it.apkSizeBytes },
            totalDataBytes = apps.sumOf { it.dataSizeBytes },
            totalCacheBytes = apps.sumOf { it.cacheSizeBytes },
            grandTotalBytes = apps.sumOf { it.totalSizeBytes },
            userAppsTotalBytes = userApps.sumOf { it.totalSizeBytes },
            topAppsBySize = top,
        )
    }

    // ---------------------------------------------------------------- internals

    private class AppUsage(var apk: Long = 0, var data: Long = 0, var cache: Long = 0)

    /** 申请的全部权限及是否危险权限。 */
    fun permissionsOf(packageName: String): List<Pair<String, Boolean>> {
        val pm = context.packageManager
        val pkg = runCatching { pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS) }.getOrNull()
            ?: return emptyList()
        val requested = pkg.requestedPermissions ?: return emptyList()
        return requested.map { name ->
            val dangerous = runCatching {
                val info = pm.getPermissionInfo(name, 0)
                (info.protectionLevel and android.content.pm.PermissionInfo.PROTECTION_DANGEROUS) != 0
            }.getOrDefault(false)
            name to dangerous
        }
    }

    /** 签名证书 SHA-256（十六进制）。 */
    fun signatureSha256(packageName: String): String {
        val pm = context.packageManager
        val bytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pkg = runCatching { pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull()
            val sigs = pkg?.signingInfo?.let { si ->
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            }
            sigs?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val pkg = runCatching { pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES) }.getOrNull()
            @Suppress("DEPRECATION")
            pkg?.signatures?.firstOrNull()?.toByteArray()
        }
        if (bytes == null) return ""
        return java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    private fun computeUsage(app: ApplicationInfo): AppUsage {
        // 1) 首选 StorageStatsManager：需要「使用情况访问」权限才能查其它应用，
        //    拿到的是系统口径的 appBytes(APK 含 split) / dataBytes / cacheBytes。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val viaStats = runCatching {
                val sm = context.getSystemService(StorageStatsManager::class.java)
                val st = sm.queryStatsForPackage(
                    StorageManager.UUID_DEFAULT, app.packageName, Process.myUserHandle(),
                )
                val cache = st.cacheBytes.coerceIn(0L, st.dataBytes)
                AppUsage(
                    apk = st.appBytes,
                    data = (st.dataBytes - cache).coerceAtLeast(0L),
                    cache = cache,
                )
            }.getOrNull()
            if (viaStats != null && viaStats.apk > 0) return viaStats
        }

        // 2) 回退：APK 文件大小 + 直接遍历数据目录（仅本应用自身可读）
        val usage = AppUsage()
        usage.apk = sizeOf(File(app.sourceDir)) + splitApksSize(app)
        val dir = app.dataDir
        if (dir != null) {
            val dataDir = File(dir)
            val cacheDir = File(dir, "cache")
            usage.data = dirSize(dataDir) - dirSize(cacheDir)
            usage.cache = dirSize(cacheDir)
        }
        return usage
    }

    private fun splitApksSize(app: ApplicationInfo): Long {
        val splits = app.splitSourceDirs ?: return 0
        return splits.sumOf { sizeOf(File(it)) }
    }

    private fun sizeOf(file: File): Long = if (file.exists()) file.length() else 0L

    /** 目录递归求和；无权限或不存在时返回 0。 */
    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkBottomUp().filter { it.isFile }
            .sumOf { it.length() }
            .let { runCatching { it }.getOrDefault(0L) }
    }

    private fun ApplicationInfo.toAppInfo(pkg: PackageInfo, usage: AppUsage): AppInfo {
        val pm = context.packageManager
        val isSystem = (flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val isUpdatedSystem = (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        val total = usage.apk + usage.data + usage.cache
        val versionCodeLong = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkg.longVersionCode
        } else {
            @Suppress("DEPRECATION") pkg.versionCode.toLong()
        }
        return AppInfo(
            packageName = packageName,
            appName = loadLabel(pm).toString(),
            versionName = pkg.versionName ?: "",
            versionCode = versionCodeLong,
            isSystemApp = isSystem,
            isUpdatedSystemApp = isUpdatedSystem,
            isEnabled = enabled,
            apkSizeBytes = usage.apk,
            dataSizeBytes = usage.data,
            cacheSizeBytes = usage.cache,
            totalSizeBytes = total,
            firstInstallTime = pkg.firstInstallTime,
            lastUpdateTime = pkg.lastUpdateTime,
            targetSdk = targetSdkVersion,
            minSdk = minSdkVersion,
            apkPath = sourceDir ?: "",
            category = categoryNameOf(pm),
        )
    }

    private fun ApplicationInfo.categoryNameOf(pm: android.content.pm.PackageManager): String {
        return when (category) {
            ApplicationInfo.CATEGORY_AUDIO -> "audio"
            ApplicationInfo.CATEGORY_GAME -> "game"
            ApplicationInfo.CATEGORY_IMAGE -> "image"
            ApplicationInfo.CATEGORY_SOCIAL -> "social"
            ApplicationInfo.CATEGORY_VIDEO -> "video"
            ApplicationInfo.CATEGORY_NEWS -> "news"
            ApplicationInfo.CATEGORY_MAPS -> "maps"
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
            else -> "other"
        }
    }
}
