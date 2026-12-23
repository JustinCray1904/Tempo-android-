package com.example.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Artwork-derived color palette + pre-blurred ambient backdrop bitmap
 * driving Now Playing's full-bleed background, stationary ambient blob,
 * tinted circular cover drop shadow, and radial visualizer bars.
 * Works identically on Android 9 (API 28) through Android 16+.
 */
@Immutable
data class ArtworkPalette(
    val primary: Color,
    val secondary: Color,
    val glow: Color,
    val shadow: Color,
    val backdropTop: Color,
    val backdropBottom: Color,
    val blurredBackdrop: ImageBitmap? = null
)

object ArtworkColorExtractor {
    private val cache = ConcurrentHashMap<String, ArtworkPalette>()

    fun fallback(accent: Color, secondary: Color): ArtworkPalette = ArtworkPalette(
        primary = accent,
        secondary = secondary,
        glow = accent,
        shadow = accent,
        backdropTop = accent,
        backdropBottom = secondary,
        blurredBackdrop = null
    )

    suspend fun extract(
        context: Context,
        artUri: String?,
        fallbackPrimary: Color,
        fallbackSecondary: Color
    ): ArtworkPalette {
        if (artUri.isNullOrBlank()) return fallback(fallbackPrimary, fallbackSecondary)
        cache[artUri]?.let { return it }

        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = decodeSmallBitmap(context, Uri.parse(artUri)) ?: return@runCatching null
                val palette = computeFromBitmap(bitmap, fallbackPrimary, fallbackSecondary)
                if (!bitmap.isRecycled) bitmap.recycle()
                palette
            }.getOrNull()
        } ?: return fallback(fallbackPrimary, fallbackSecondary)

        cache[artUri] = extracted
        return extracted
    }

    private val customBgCache = ConcurrentHashMap<String, ImageBitmap>()

    /**
     * Decodes and blurs a user-selected background image off the main thread.
     * Supports Android 9 (API 28) through Android 16+ with user-controlled [blurRadius]
     * clamped to at least [minBlur] so UI text stays legible everywhere.
     */
    suspend fun loadBlurredBackground(
        context: Context,
        imageUri: String?,
        blurRadius: Float,
        minBlur: Float = 0f
    ): ImageBitmap? {
        if (imageUri.isNullOrBlank()) return null
        val safeBlur = blurRadius.coerceIn(minBlur.coerceAtLeast(0f), 60f)
        val quantized = if (safeBlur < 0.5f) 0 else (safeBlur / 2f).toInt().coerceAtLeast(1) * 2
        val cacheKey = "${imageUri}__b$quantized"
        customBgCache[cacheKey]?.let { return it }

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(imageUri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                val targetMaxEdge = if (quantized == 0) 960 else 480
                val maxDim = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                var sample = 1
                while (maxDim / sample > targetMaxEdge) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                } ?: return@runCatching null

                if (quantized == 0) {
                    return@runCatching decoded.asImageBitmap()
                }

                // Scale proportionally to max edge 180px for silky fast 3-pass Gaussian-like blur
                val scale = 180f / max(decoded.width, decoded.height).coerceAtLeast(1).toFloat()
                val tw = (decoded.width * scale).toInt().coerceIn(48, 180)
                val th = (decoded.height * scale).toInt().coerceIn(48, 180)
                val small = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (small !== decoded && !decoded.isRecycled) decoded.recycle()

                val boxRadius = ((safeBlur / 60f) * 14f).toInt().coerceIn(1, 14)
                val out = applyBoxBlur(small, boxRadius, passes = 3)
                if (out !== small && !small.isRecycled) small.recycle()
                out.asImageBitmap()
            }.getOrNull()
        } ?: return null

        if (customBgCache.size > 8) customBgCache.clear()
        customBgCache[cacheKey] = result
        return result
    }

    private fun applyBoxBlur(source: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = source.width
        val h = source.height
        var src = IntArray(w * h)
        var dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        repeat(passes) {
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
                    val x0 = (x - radius).coerceAtLeast(0)
                    val x1 = (x + radius).coerceAtMost(w - 1)
                    for (ix in x0..x1) {
                        val c = src[rowOff + ix]
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                        count++
                    }
                    dst[rowOff + x] = (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                }
            }
            for (x in 0 until w) {
                for (y in 0 until h) {
                    var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
                    val y0 = (y - radius).coerceAtLeast(0)
                    val y1 = (y + radius).coerceAtMost(h - 1)
                    for (iy in y0..y1) {
                        val c = dst[iy * w + x]
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                        count++
                    }
                    src[y * w + x] = (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(src, 0, w, 0, 0, w, h)
        return out
    }

    private fun decodeSmallBitmap(context: Context, uri: Uri): Bitmap? {
        // 1. Primary path: ContentResolver (handles content://, file://, android.resource://)
        val fromStream = runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sample = 1
            while (maxDim / sample > 192) sample *= 2

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }.getOrNull()

        // 2. Fallback for raw android.resource:// IDs opened via Resources directly
        val fromRes = fromStream ?: runCatching {
            if (uri.scheme == "android.resource") {
                val resId = uri.lastPathSegment?.toIntOrNull()
                if (resId != null) {
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = 4
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    BitmapFactory.decodeResource(context.resources, resId, opts)
                } else null
            } else null
        }.getOrNull()

        // 3. Fallback for embedded audio artwork
        val raw = fromRes ?: runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                val bytes = mmr.embeddedPicture
                if (bytes != null && bytes.isNotEmpty()) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } else null
            } finally {
                runCatching { mmr.release() }
            }
        }.getOrNull() ?: return null

        return if (raw.width > 96 || raw.height > 96) {
            val scaled = Bitmap.createScaledBitmap(raw, 72, 72, true)
            if (scaled !== raw) raw.recycle()
            scaled
        } else raw
    }

    private fun computeFromBitmap(
        bitmap: Bitmap,
        fallbackPrimary: Color,
        fallbackSecondary: Color
    ): ArtworkPalette {
        val bucketCount = 12
        val bucketWeight = FloatArray(bucketCount)
        val bucketR = FloatArray(bucketCount)
        val bucketG = FloatArray(bucketCount)
        val bucketB = FloatArray(bucketCount)

        val hsl = FloatArray(3)
        var sumR = 0f
        var sumG = 0f
        var sumB = 0f
        var totalPixels = 0

        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 180) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            sumR += r
            sumG += g
            sumB += b
            totalPixels++

            ColorUtils.RGBToHSL(r, g, b, hsl)
            val hue = hsl[0]
            val sat = hsl[1]
            val lum = hsl[2]

            if (lum < 0.08f || lum > 0.94f) continue
            val lumWeight = 1f - kotlin.math.abs(lum - 0.50f) * 1.3f
            val weight = (sat * 2.1f + 0.15f) * lumWeight.coerceAtLeast(0.12f)
            val idx = ((hue / 30f).toInt()).coerceIn(0, bucketCount - 1)
            bucketWeight[idx] += weight
            bucketR[idx] += r * weight
            bucketG[idx] += g * weight
            bucketB[idx] += b * weight
        }

        val sortedBuckets = (0 until bucketCount)
            .filter { bucketWeight[it] > 0f }
            .sortedByDescending { bucketWeight[it] }

        val dominantColor = if (sortedBuckets.isNotEmpty()) {
            val i = sortedBuckets[0]
            luminousColor(
                bucketR[i] / bucketWeight[i],
                bucketG[i] / bucketWeight[i],
                bucketB[i] / bucketWeight[i],
                minLum = 0.46f,
                maxLum = 0.70f,
                minSat = 0.42f
            )
        } else if (totalPixels > 0) {
            luminousColor(
                sumR / totalPixels,
                sumG / totalPixels,
                sumB / totalPixels,
                minLum = 0.44f,
                maxLum = 0.66f,
                minSat = 0.25f
            )
        } else {
            fallbackPrimary
        }

        val primaryBucket = sortedBuckets.firstOrNull() ?: 0
        val secondaryBucket = sortedBuckets.drop(1).firstOrNull { b ->
            val d = kotlin.math.abs(b - primaryBucket)
            min(d, bucketCount - d) >= 2
        } ?: sortedBuckets.getOrNull(1)

        val secondaryColor = if (secondaryBucket != null && bucketWeight[secondaryBucket] > 0f) {
            luminousColor(
                bucketR[secondaryBucket] / bucketWeight[secondaryBucket],
                bucketG[secondaryBucket] / bucketWeight[secondaryBucket],
                bucketB[secondaryBucket] / bucketWeight[secondaryBucket],
                minLum = 0.42f,
                maxLum = 0.68f,
                minSat = 0.40f
            )
        } else {
            val shiftHsl = FloatArray(3)
            ColorUtils.colorToHSL(colorToArgb(dominantColor), shiftHsl)
            shiftHsl[0] = (shiftHsl[0] + 45f) % 360f
            shiftHsl[1] = shiftHsl[1].coerceAtLeast(0.45f)
            shiftHsl[2] = shiftHsl[2].coerceIn(0.44f, 0.68f)
            Color(ColorUtils.HSLToColor(shiftHsl))
        }

        val glowColor = Color(
            ColorUtils.blendARGB(colorToArgb(dominantColor), colorToArgb(secondaryColor), 0.30f)
        )

        val shadowHsl = FloatArray(3)
        ColorUtils.colorToHSL(colorToArgb(dominantColor), shadowHsl)
        shadowHsl[2] = shadowHsl[2].coerceIn(0.16f, 0.38f)
        val shadowColor = Color(ColorUtils.HSLToColor(shadowHsl))

        val topHsl = FloatArray(3)
        ColorUtils.colorToHSL(colorToArgb(dominantColor), topHsl)
        topHsl[2] = topHsl[2].coerceIn(0.20f, 0.38f)
        val backdropTop = Color(ColorUtils.HSLToColor(topHsl))

        val botHsl = FloatArray(3)
        ColorUtils.colorToHSL(colorToArgb(secondaryColor), botHsl)
        botHsl[2] = botHsl[2].coerceIn(0.14f, 0.30f)
        val backdropBottom = Color(ColorUtils.HSLToColor(botHsl))

        val blurred = createSmoothBlurredBackdrop(bitmap)

        return ArtworkPalette(
            primary = dominantColor,
            secondary = secondaryColor,
            glow = glowColor,
            shadow = shadowColor,
            backdropTop = backdropTop,
            backdropBottom = backdropBottom,
            blurredBackdrop = blurred.asImageBitmap()
        )
    }

    /**
     * Generates a silky Gaussian-like blurred artwork backdrop compatible with Android 9+ (API 28).
     * Operates on a tiny 56x56 copy so it takes < 2ms off the main thread and uses ~12 KB RAM.
     */
    private fun createSmoothBlurredBackdrop(source: Bitmap): Bitmap {
        val targetSize = 56
        val small = Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
        val w = small.width
        val h = small.height
        var src = IntArray(w * h)
        var dst = IntArray(w * h)
        small.getPixels(src, 0, w, 0, 0, w, h)

        val radius = 5
        // 3 separable box-blur passes closely approximate a true Gaussian blur
        repeat(3) {
            // Horizontal pass
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    var count = 0
                    val x0 = (x - radius).coerceAtLeast(0)
                    val x1 = (x + radius).coerceAtMost(w - 1)
                    for (ix in x0..x1) {
                        val c = src[rowOff + ix]
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                        count++
                    }
                    dst[rowOff + x] = (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                for (y in 0 until h) {
                    var rSum = 0
                    var gSum = 0
                    var bSum = 0
                    var count = 0
                    val y0 = (y - radius).coerceAtLeast(0)
                    val y1 = (y + radius).coerceAtMost(h - 1)
                    for (iy in y0..y1) {
                        val c = dst[iy * w + x]
                        rSum += (c ushr 16) and 0xFF
                        gSum += (c ushr 8) and 0xFF
                        bSum += c and 0xFF
                        count++
                    }
                    src[y * w + x] = (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(src, 0, w, 0, 0, w, h)
        if (small !== source && !small.isRecycled) small.recycle()
        return out
    }

    private fun luminousColor(
        r: Float,
        g: Float,
        b: Float,
        minLum: Float,
        maxLum: Float,
        minSat: Float
    ): Color {
        val hsl = FloatArray(3)
        ColorUtils.RGBToHSL(
            r.toInt().coerceIn(0, 255),
            g.toInt().coerceIn(0, 255),
            b.toInt().coerceIn(0, 255),
            hsl
        )
        hsl[1] = max(hsl[1], minSat).coerceAtMost(0.94f)
        hsl[2] = hsl[2].coerceIn(minLum, maxLum)
        return Color(ColorUtils.HSLToColor(hsl))
    }

    private fun colorToArgb(color: Color): Int {
        return android.graphics.Color.argb(
            (color.alpha * 255f).toInt().coerceIn(0, 255),
            (color.red * 255f).toInt().coerceIn(0, 255),
            (color.green * 255f).toInt().coerceIn(0, 255),
            (color.blue * 255f).toInt().coerceIn(0, 255)
        )
    }
}
