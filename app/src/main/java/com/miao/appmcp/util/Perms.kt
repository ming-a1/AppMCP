package com.miao.appmcp.util

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings

/** 权限检查小工具。 */
object Perms {

    /** 国产 ROM 额外增加的「获取应用列表」运行时权限 */
    const val PERM_GET_INSTALLED_APPS = "com.android.permission.GET_INSTALLED_APPS"

    /** 是否已授予「使用情况访问」权限（PACKAGE_USAGE_STATS），用于 StorageStats 精确大小。 */
    fun hasUsageStats(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = runCatching {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }.getOrDefault(AppOpsManager.MODE_ERRORED)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * 是否已获得「获取应用列表」权限。
     * 标准 Android 没有这个权限（QUERY_ALL_PACKAGES 安装时生效），直接视为已授权；
     * 只有设备确实定义了这个权限（国产 ROM）时才检查运行时授权状态。
     */
    fun hasInstalledAppsAccess(context: Context): Boolean {
        val defined = runCatching {
            context.packageManager.getPermissionInfo(PERM_GET_INSTALLED_APPS, 0)
        }.isSuccess
        if (!defined) return true
        return context.checkSelfPermission(PERM_GET_INSTALLED_APPS) == PackageManager.PERMISSION_GRANTED
    }

    /** 跳转到本应用的权限设置页（优先 MIUI 权限编辑器，失败退回应用详情页）。 */
    fun openInstalledAppsSettings(context: Context) {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity",
            )
            putExtra("extra_pkgname", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { context.startActivity(miui) }.onFailure {
            runCatching { context.startActivity(fallback) }
        }
    }
}
