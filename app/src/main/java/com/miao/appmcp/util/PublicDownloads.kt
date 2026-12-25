package com.miao.appmcp.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.InputStream

/** 写入公共下载文件夹（Download/）：Android 10+ 走 MediaStore，8/9 用公共目录。 */
object PublicDownloads {
    const val MIME_APK = "application/vnd.android.package-archive"
    const val MIME_TEXT = "text/plain"

    /** 把输入流写入 Download/，返回写入字节数。 */
    fun write(context: Context, fileName: String, mimeType: String, input: InputStream): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: error("无法在公共下载文件夹创建文件")
            try {
                val out = resolver.openOutputStream(uri) ?: error("无法写入下载文件")
                val n = input.use { i -> out.use { o -> i.copyTo(o) } }
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                n
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            input.use { i -> file.outputStream().use { o -> i.copyTo(o) } }
        }
    }

    fun writeText(context: Context, fileName: String, text: String): Long =
        write(context, fileName, MIME_TEXT, text.byteInputStream(Charsets.UTF_8))
}
