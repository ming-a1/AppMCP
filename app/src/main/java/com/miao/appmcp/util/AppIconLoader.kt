package com.miao.appmcp.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 应用图标异步加载 + 内存 LRU 缓存。 */
object AppIconLoader {
    private val cache = LruCache<String, ImageBitmap>(256)

    fun cached(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun load(context: Context, packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(packageName)?.let { return@withContext it }
            val bmp = runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(b)
                drawable.setBounds(0, 0, 96, 96)
                drawable.draw(canvas)
                b
            }.getOrNull() ?: return@withContext null
            val ib = bmp.asImageBitmap()
            cache.put(packageName, ib)
            ib
        }
    }
}
