package com.asedwa.kawaiideezer.theme

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.plasmawave_core.extractArtworkColors

data class ExtractedArtworkColors(
    val dominant: Color,
    val secondary: Color,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val accent: Color
)

object DynamicThemeHelper {
    private val cache = LruCache<String, ExtractedArtworkColors>(64)

    private fun cacheKey(url: String, calmMode: Boolean): String =
        "$url|${if (calmMode) "calm" else "legacy"}|v3"

    fun getCachedColors(url: String?, calmMode: Boolean = true): ExtractedArtworkColors? {
        if (url.isNullOrBlank()) return null
        val cacheKey = cacheKey(url, calmMode)
        return cache.get(cacheKey)
    }

    suspend fun extractColors(context: Context, url: String?, calmMode: Boolean = true): ExtractedArtworkColors? {
        if (url.isNullOrBlank()) return null
        val cacheKey = cacheKey(url, calmMode)
        cache.get(cacheKey)?.let { return it }

        return try {
            val bitmap = withContext(Dispatchers.IO) {
                val loader = context.imageLoader
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(96, 96)
                    .allowHardware(false)
                    .build()
                val result = (loader.execute(request) as? SuccessResult)?.drawable
                (result as? BitmapDrawable)?.bitmap
            } ?: return null

            withContext(Dispatchers.Default) {
                // Color analysis and palette mapping live in Rust (core-themes).
                val w = bitmap.width
                val h = bitmap.height
                val pixels = IntArray(w * h)
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                val rustColors = extractArtworkColors(
                    pixels = pixels.map { it.toUInt() },
                    width = w.toUInt(),
                    height = h.toUInt(),
                    calmMode = calmMode
                )
                val extracted = ExtractedArtworkColors(
                    dominant = Color(rustColors.dominantArgb.toInt()),
                    secondary = Color(rustColors.secondaryArgb.toInt()),
                    backgroundTop = Color(rustColors.backgroundTopArgb.toInt()),
                    backgroundBottom = Color(rustColors.backgroundBottomArgb.toInt()),
                    accent = Color(rustColors.accentArgb.toInt())
                )
                cache.put(cacheKey, extracted)
                extracted
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
