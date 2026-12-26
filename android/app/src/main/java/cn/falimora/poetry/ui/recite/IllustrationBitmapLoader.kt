package cn.falimora.poetry.ui.recite

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * 绘本图片分级降采样与有界内存缓存：
 * 统一使用 RGB_565（绘本无透明通道，单张内存减半）防止平板连续切诗 OOM。
 */
object IllustrationBitmapLoader {

    enum class Tier(val maxEdgePx: Int) {
        MINI_CARD(640),
        MODAL_LARGE(1280)
    }

    private const val CACHE_MAX_KB = 12 * 1024

    private val memoryCache = object : LruCache<String, Bitmap>(CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCached(cacheKey: String, tier: Tier): Bitmap? {
        return memoryCache.get("${cacheKey}@${tier.name}")?.takeUnless { it.isRecycled }
    }

    suspend fun load(file: File, cacheKey: String, tier: Tier): Bitmap? {
        val fullKey = "${cacheKey}@${tier.name}"
        memoryCache.get(fullKey)?.takeUnless { it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            memoryCache.get(fullKey)?.takeUnless { it.isRecycled }?.let { return@withContext it }
            val decoded = decodeSampledBitmap(file, tier.maxEdgePx) ?: return@withContext null
            memoryCache.put(fullKey, decoded)
            decoded
        }
    }

    private fun decodeSampledBitmap(file: File, maxEdgePx: Int): Bitmap? {
        if (!file.isFile || file.length() <= 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(srcW, srcH, maxEdgePx)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, decodeOpts) }.getOrNull()
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        var inSampleSize = 1
        val longEdge = max(width, height)
        while (longEdge / (inSampleSize * 2) >= maxEdgePx) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
