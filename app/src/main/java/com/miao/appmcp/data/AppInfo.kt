package com.miao.appmcp.data

import kotlinx.serialization.Serializable

/** 单个应用的完整信息（用于详情展示与 MCP 输出）。 */
@Serializable
data class AppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val isUpdatedSystemApp: Boolean,
    val isEnabled: Boolean,
    /** APK 本体占用（由getCodePath 的文件大小；系统应用为只读分区占用）。 */
    val apkSizeBytes: Long,
    /** 应用数据目录占用（仅用户应用可精确统计）。 */
    val dataSizeBytes: Long,
    /** 应用缓存目录占用（仅用户应用可精确统计）。 */
    val cacheSizeBytes: Long,
    /** 完整大小 = APK + 数据 + 缓存。 */
    val totalSizeBytes: Long,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    val targetSdk: Int,
    val minSdk: Int,
    val apkPath: String,
    val category: String,
)

/** 存储概览（MCP 工具 [storage_overview] 的输出）。 */
@Serializable
data class StorageOverview(
    val totalApps: Int,
    val userApps: Int,
    val systemApps: Int,
    val totalApkBytes: Long,
    val totalDataBytes: Long,
    val totalCacheBytes: Long,
    val grandTotalBytes: Long,
    /** 用户应用合计大小（系统应用通常在只读分区，不占用户空间）。 */
    val userAppsTotalBytes: Long,
    /** 占用最大的前 N 个应用。 */
    val topAppsBySize: List<SizeRank>,
)

@Serializable
data class SizeRank(val packageName: String, val appName: String, val totalSizeBytes: Long)
