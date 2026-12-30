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
import kotlin.math.roundToInt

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
    val blurredBackdrop: ImageBitmap? = null,
    val isMonochrome: Boolean = false,
    val contentZoom: Float = 1f,
    val auroraColors: List<Color> = emptyList(),
    val dominantColor: Color? = null,
    val ambientColors: AmbientColors? = null
)

@Immutable
data class LightModeArtworkWash(
    val topWash: Color,
    val midWash: Color,
    val bottomWash: Color,
    val controlPrimary: Color,
    val controlSecondary: Color
)

object ArtworkColorExtractor {
    private val cache = ConcurrentHashMap<String, ArtworkPalette>()

    fun lightModeTintedWash(
        artPalette: ArtworkPalette,
        baseBackground: Color
    ): LightModeArtworkWash {
        if (artPalette.isMonochrome) {
            return LightModeArtworkWash(
                topWash = Color(0xFFDADEE8),
                midWash = Color(0xFFE7EAF2),
                bottomWash = baseBackground,
                controlPrimary = Color(0xFF333744),
                controlSecondary = Color(0xFF5C6475)
            )
        }
        val pHsl = FloatArray(3)
        val sHsl = FloatArray(3)
        ColorUtils.colorToHSL(colorToArgb(artPalette.primary), pHsl)
        ColorUtils.colorToHSL(colorToArgb(artPalette.secondary), sHsl)

        val ctrlPriHsl = floatArrayOf(pHsl[0], max(pHsl[1], 0.42f).coerceAtMost(0.92f), pHsl[2].coerceIn(0.34f, 0.50f))
        val ctrlSecHsl = floatArrayOf(sHsl[0], max(sHsl[1], 0.36f).coerceAtMost(0.88f), sHsl[2].coerceIn(0.38f, 0.56f))

        val washTopHsl = floatArrayOf(pHsl[0], (pHsl[1] * 0.62f).coerceIn(0.28f, 0.58f), 0.80f)
        val washMidHsl = floatArrayOf(sHsl[0], (sHsl[1] * 0.52f).coerceIn(0.22f, 0.50f), 0.86f)
        val washBotTint = Color(ColorUtils.HSLToColor(floatArrayOf(pHsl[0], (pHsl[1] * 0.42f).coerceIn(0.18f, 0.42f), 0.91f)))

        val safeCtrlPri = CoverPalette.ensureContrast(
            Color(ColorUtils.HSLToColor(ctrlPriHsl)),
            baseBackground,
            4.5
        )
        val safeCtrlSec = CoverPalette.ensureContrast(
            Color(ColorUtils.HSLToColor(ctrlSecHsl)),
            baseBackground,
            4.5
        )

        return LightModeArtworkWash(
            topWash = Color(ColorUtils.HSLToColor(washTopHsl)),
            midWash = Color(ColorUtils.HSLToColor(washMidHsl)),
            bottomWash = androidx.compose.ui.graphics.lerp(baseBackground, washBotTint, 0.48f),
            controlPrimary = safeCtrlPri,
            controlSecondary = safeCtrlSec
        )
    }

    fun evict(cacheKey: String) {
        cache.remove(cacheKey)
    }

    fun fallback(accent: Color, secondary: Color): ArtworkPalette {
        val around = CoverPalette.around(accent)
        return ArtworkPalette(
            primary = accent,
            secondary = secondary,
            glow = accent,
            shadow = Color.Black,
            backdropTop = Color.Black,
            backdropBottom = Color.Black,
            blurredBackdrop = null,
            isMonochrome = false,
            contentZoom = 1f,
            auroraColors = around,
            dominantColor = null,
            ambientColors = CoverPalette.computeAmbientColors(around, accent)
        )
    }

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

    suspend fun extractFromBytes(
        cacheKey: String,
        bytes: ByteArray?,
        fallbackPrimary: Color,
        fallbackSecondary: Color
    ): ArtworkPalette {
        if (bytes == null || bytes.isEmpty()) return fallback(fallbackPrimary, fallbackSecondary)
        cache[cacheKey]?.let { return it }

        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                val scaled = if (max(bitmap.width, bitmap.height) > 160) {
                    val scale = 160f / max(bitmap.width, bitmap.height)
                    Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * scale).toInt().coerceAtLeast(1),
                        (bitmap.height * scale).toInt().coerceAtLeast(1),
                        true
                    ).also { if (!bitmap.isRecycled) bitmap.recycle() }
                } else {
                    bitmap
                }
                val palette = computeFromBitmap(scaled, fallbackPrimary, fallbackSecondary)
                if (!scaled.isRecycled) scaled.recycle()
                palette
            }.getOrNull()
        } ?: return fallback(fallbackPrimary, fallbackSecondary)

        cache[cacheKey] = extracted
        return extracted
    }

    private val customBgCache = ConcurrentHashMap<String, ImageBitmap>()

    /**
     * Decodes and blurs a user-selected background image off the main thread.
     * Calibrated: 0dp is 100% sharp (unblurred). Low values (1-5dp) are truly gentle
     * without aggressive downsampling so 1% does not look like 6% blur!
     */
    suspend fun loadBlurredBackground(
        context: Context,
        imageUri: String?,
        blurRadius: Float,
        minBlur: Float = 0f
    ): ImageBitmap? {
        if (imageUri.isNullOrBlank()) return null
        val safeBlur = blurRadius.coerceIn(minBlur.coerceAtLeast(0f), 60f)
        if (safeBlur < 0.5f) {
            val cacheKey = "${imageUri}__sharp"
            customBgCache[cacheKey]?.let { return it }
            val sharp = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(imageUri)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    var sample = 1
                    val maxDim = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                    while (maxDim / sample > 1080) sample *= 2
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }?.asImageBitmap()
                }.getOrNull()
            } ?: return null
            customBgCache[cacheKey] = sharp
            return sharp
        }

        val quantized = (safeBlur * 2f).roundToInt()
        val cacheKey = "${imageUri}__b$quantized"
        customBgCache[cacheKey]?.let { return it }

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(imageUri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                // Adaptive target edge so subtle blur (1-6dp) maintains high fidelity
                val targetMaxEdge = if (safeBlur <= 6f) 720 else if (safeBlur <= 16f) 480 else 240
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

                val scale = targetMaxEdge.toFloat() / max(decoded.width, decoded.height).coerceAtLeast(1).toFloat()
                val tw = (decoded.width * scale).toInt().coerceAtLeast(48)
                val th = (decoded.height * scale).toInt().coerceAtLeast(48)
                val scaledBmp = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (scaledBmp !== decoded && !decoded.isRecycled) decoded.recycle()

                val boxRadius = if (safeBlur <= 3f) 1 else ((safeBlur / 60f) * 12f).toInt().coerceIn(1, 12)
                val passes = if (safeBlur <= 2f) 1 else if (safeBlur <= 8f) 2 else 3
                val out = applyBoxBlur(scaledBmp, boxRadius, passes = passes)
                if (out !== scaledBmp && !scaledBmp.isRecycled) scaledBmp.recycle()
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

    internal fun computeFromBitmap(
        bitmap: Bitmap,
        fallbackPrimary: Color,
        fallbackSecondary: Color
    ): ArtworkPalette {
        val bucketCount = 24
        val bucketWeight = FloatArray(bucketCount)
        val bucketR = FloatArray(bucketCount)
        val bucketG = FloatArray(bucketCount)
        val bucketB = FloatArray(bucketCount)
        val bucketPixelCount = IntArray(bucketCount)

        // Separate vibrant/lightVibrant/darkVibrant candidates for cleaner swatch selection
        val vibrantWeight = FloatArray(bucketCount)
        val vibrantR = FloatArray(bucketCount)
        val vibrantG = FloatArray(bucketCount)
        val vibrantB = FloatArray(bucketCount)
        val vibrantCount = IntArray(bucketCount)

        val lightVibrantWeight = FloatArray(bucketCount)
        val lightVibrantR = FloatArray(bucketCount)
        val lightVibrantG = FloatArray(bucketCount)
        val lightVibrantB = FloatArray(bucketCount)
        val lightVibrantCount = IntArray(bucketCount)

        val darkVibrantWeight = FloatArray(bucketCount)
        val darkVibrantR = FloatArray(bucketCount)
        val darkVibrantG = FloatArray(bucketCount)
        val darkVibrantB = FloatArray(bucketCount)
        val darkVibrantCount = IntArray(bucketCount)

        val hsl = FloatArray(3)
        var sumR = 0f
        var sumG = 0f
        var sumB = 0f
        var totalPixels = 0
        var totalSatSum = 0f
        var totalLumSum = 0f
        var satPixels = 0
        var chromaticPixels = 0
        var darkPixels = 0

        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val letterboxZoom = detectLetterboxZoom(pixels, w, h)
        val coverPaletteColors = CoverPalette.fromPixels(pixels, w, h)
        val pcDominantColor = CoverPalette.dominantColor(pixels, w, h)
        val ambientColors = CoverPalette.computeAmbientColors(coverPaletteColors, fallbackPrimary)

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
            totalLumSum += lum

            if (lum < 0.14f) darkPixels++

            // Actual RGB channel spread prevents near-black/grey compression tint noise
            // (e.g., RGB(8, 12, 8)) from inflating HSL saturation and picking phantom greens/browns.
            val chroma = (max(max(r, g), b) - min(min(r, g), b)) / 255f
            val isRealChromatic = (chroma >= 0.095f && sat >= 0.18f && lum in 0.07f..0.92f) ||
                (chroma >= 0.055f && sat >= 0.24f && lum in 0.05f..0.28f)

            if (lum in 0.03f..0.97f) {
                totalSatSum += if (chroma >= 0.08f) sat else 0f
                satPixels++
                if (isRealChromatic) chromaticPixels++
            }

            // Strictly accumulate genuine chromatic pixels into hue buckets
            if (!isRealChromatic) continue

            val satBoost = sat * sat * 3.8f + chroma * 1.4f + 0.35f
            val lumWeight = 1f - kotlin.math.abs(lum - 0.50f) * 1.05f
            val weight = satBoost * lumWeight.coerceAtLeast(0.22f)
            val idx = ((hue / (360f / bucketCount)).toInt()).coerceIn(0, bucketCount - 1)
            bucketWeight[idx] += weight
            bucketR[idx] += r * weight
            bucketG[idx] += g * weight
            bucketB[idx] += b * weight
            bucketPixelCount[idx]++

            if (sat >= 0.24f && lum in 0.26f..0.76f) {
                vibrantWeight[idx] += weight * 1.35f
                vibrantR[idx] += r * weight * 1.35f
                vibrantG[idx] += g * weight * 1.35f
                vibrantB[idx] += b * weight * 1.35f
                vibrantCount[idx]++
            } else if (sat >= 0.18f && lum > 0.76f && lum <= 0.92f) {
                lightVibrantWeight[idx] += weight
                lightVibrantR[idx] += r * weight
                lightVibrantG[idx] += g * weight
                lightVibrantB[idx] += b * weight
                lightVibrantCount[idx]++
            } else if (sat >= 0.22f && lum >= 0.08f && lum < 0.26f) {
                darkVibrantWeight[idx] += weight * 1.05f
                darkVibrantR[idx] += r * weight * 1.05f
                darkVibrantG[idx] += g * weight * 1.05f
                darkVibrantB[idx] += b * weight * 1.05f
                darkVibrantCount[idx]++
            }
        }

        val avgSat = if (satPixels > 0) totalSatSum / satPixels else 0f
        val avgLum = if (totalPixels > 0) totalLumSum / totalPixels else 0.25f
        val darkFraction = if (totalPixels > 0) darkPixels.toFloat() / totalPixels.toFloat() else 1f
        val chromaticRatio = if (satPixels > 0) chromaticPixels.toFloat() / satPixels.toFloat() else 0f
        val isDarkDominant = darkFraction >= 0.45f || avgLum < 0.22f

        val minPrimaryCount = max(6, (totalPixels * 0.025f).toInt())
        val minSecondaryCount = max(6, (totalPixels * 0.035f).toInt())

        val sortedBuckets = (0 until bucketCount)
            .filter { bucketWeight[it] > 0f && bucketPixelCount[it] >= minPrimaryCount }
            .sortedByDescending { bucketWeight[it] }

        // Require >=12% genuinely chromatic pixels so tiny edge hues/labels on monochrome covers
        // (e.g. black/white/grey covers with minor red accents) never trigger a colored glow.
        val isMonochrome = sortedBuckets.isEmpty() || chromaticRatio < 0.12f

        if (isMonochrome) {
            val isBrightMono = avgLum >= 0.56f
            val primaryTone = if (isBrightMono) Color(0xFFF8FAFC) else Color(0xFFE5E7EB)
            val secondaryTone = if (isBrightMono) Color(0xFFCBD5E1) else Color(0xFF8A909B)
            val glowTone = if (isBrightMono) Color(0x66FFFFFF) else Color(0x48D1D5DB)
            val topTone = when {
                isBrightMono -> Color(0xFF474A52)
                isDarkDominant -> Color(0xFF17181D)
                else -> Color(0xFF282A30)
            }
            val botTone = if (isBrightMono) Color(0xFF141519) else Color(0xFF07080A)
            val blurred = createSmoothBlurredBackdrop(bitmap)
            return ArtworkPalette(
                primary = primaryTone,
                secondary = secondaryTone,
                glow = glowTone,
                shadow = Color(0xFF000000),
                backdropTop = topTone,
                backdropBottom = botTone,
                blurredBackdrop = blurred.asImageBitmap(),
                isMonochrome = true,
                contentZoom = letterboxZoom,
                auroraColors = coverPaletteColors,
                dominantColor = null,
                ambientColors = CoverPalette.computeAmbientColors(
                    coverPaletteColors.map { c ->
                        val g = ((c.red + c.green + c.blue) / 3f).coerceIn(0f, 1f)
                        Color(g, g, g, 1f)
                    },
                    primaryTone
                )
            )
        }

        fun pickBestBucket(
            weights: FloatArray,
            counts: IntArray,
            rArr: FloatArray,
            gArr: FloatArray,
            bArr: FloatArray,
            minLum: Float,
            maxLum: Float,
            minSat: Float,
            minCount: Int
        ): Pair<Int, Color>? {
            val bestIdx = (0 until bucketCount)
                .filter { counts[it] >= minCount && weights[it] > 0f }
                .maxByOrNull { weights[it] } ?: return null
            val col = luminousColor(
                rArr[bestIdx] / weights[bestIdx],
                gArr[bestIdx] / weights[bestIdx],
                bArr[bestIdx] / weights[bestIdx],
                minLum = minLum,
                maxLum = maxLum,
                minSat = minSat
            )
            return bestIdx to col
        }

        // Priority: vibrant -> light vibrant (pastels like pale blue/pink) -> dark vibrant -> dominant chromatic bucket
        val primaryPick = pickBestBucket(vibrantWeight, vibrantCount, vibrantR, vibrantG, vibrantB, 0.44f, 0.78f, 0.30f, minPrimaryCount)
            ?: pickBestBucket(lightVibrantWeight, lightVibrantCount, lightVibrantR, lightVibrantG, lightVibrantB, 0.52f, 0.84f, 0.22f, minPrimaryCount)
            ?: pickBestBucket(darkVibrantWeight, darkVibrantCount, darkVibrantR, darkVibrantG, darkVibrantB, 0.36f, 0.62f, 0.30f, minPrimaryCount)
            ?: pickBestBucket(bucketWeight, bucketPixelCount, bucketR, bucketG, bucketB, 0.38f, 0.78f, 0.24f, minPrimaryCount)

        val dominantColor = primaryPick?.second ?: fallbackPrimary

        val primaryBucket = primaryPick?.first ?: sortedBuckets.first()
        val secondaryBucket = sortedBuckets.firstOrNull { b ->
            val d = kotlin.math.abs(b - primaryBucket)
            min(d, bucketCount - d) >= 3 && bucketPixelCount[b] >= minSecondaryCount &&
                bucketWeight[b] >= bucketWeight[primaryBucket] * 0.22f
        }

        val secondaryColor = if (secondaryBucket != null) {
            luminousColor(
                bucketR[secondaryBucket] / bucketWeight[secondaryBucket],
                bucketG[secondaryBucket] / bucketWeight[secondaryBucket],
                bucketB[secondaryBucket] / bucketWeight[secondaryBucket],
                minLum = 0.42f,
                maxLum = 0.82f,
                minSat = 0.24f
            )
        } else {
            // Single-hue cover (e.g., black + red/pink/pale-blue): keep the EXACT hue without rotating +42°
            val companionHsl = FloatArray(3)
            ColorUtils.colorToHSL(colorToArgb(dominantColor), companionHsl)
            companionHsl[2] = if (companionHsl[2] >= 0.64f) {
                (companionHsl[2] - 0.14f).coerceAtLeast(0.40f)
            } else {
                (companionHsl[2] + 0.16f).coerceAtMost(0.78f)
            }
            Color(ColorUtils.HSLToColor(companionHsl))
        }

        val glowColor = Color(
            ColorUtils.blendARGB(colorToArgb(dominantColor), colorToArgb(secondaryColor), 0.35f)
        )

        val shadowColor = Color(0xFF000000)

        // Keep dark/black-dominant covers anchored in true black/charcoal instead of saturated brown/maroon
        val topHsl = FloatArray(3)
        ColorUtils.colorToHSL(colorToArgb(dominantColor), topHsl)
        val botHsl = FloatArray(3)
        ColorUtils.colorToHSL(colorToArgb(secondaryColor), botHsl)

        if (isDarkDominant) {
            topHsl[1] = (topHsl[1] * 0.34f).coerceIn(0.08f, 0.32f)
            topHsl[2] = (topHsl[2] * 0.18f).coerceIn(0.05f, 0.10f)
            botHsl[1] = (botHsl[1] * 0.24f).coerceIn(0.04f, 0.20f)
            botHsl[2] = 0.03f
        } else {
            topHsl[1] = (topHsl[1] * 0.56f).coerceIn(0.14f, 0.58f)
            topHsl[2] = (topHsl[2] * 0.36f).coerceIn(0.08f, 0.22f)
            botHsl[1] = (botHsl[1] * 0.42f).coerceIn(0.08f, 0.44f)
            botHsl[2] = (botHsl[2] * 0.16f).coerceIn(0.03f, 0.09f)
        }
        val backdropTop = Color(ColorUtils.HSLToColor(topHsl))
        val backdropBottom = Color(ColorUtils.HSLToColor(botHsl))

        val blurred = createSmoothBlurredBackdrop(bitmap)

        return ArtworkPalette(
            primary = dominantColor,
            secondary = secondaryColor,
            glow = glowColor,
            shadow = shadowColor,
            backdropTop = backdropTop,
            backdropBottom = backdropBottom,
            blurredBackdrop = blurred.asImageBitmap(),
            isMonochrome = false,
            contentZoom = letterboxZoom,
            auroraColors = coverPaletteColors,
            dominantColor = pcDominantColor,
            ambientColors = ambientColors
        )
    }

    /**
     * Detects baked-in black horizontal or vertical letterboxing bars (common on YouTube/VEVO thumbnails)
     * and returns a subtle zoom multiplier so circular artwork fills edge-to-edge without black strips.
     */
    private fun detectLetterboxZoom(pixels: IntArray, w: Int, h: Int): Float {
        if (w < 16 || h < 16) return 1f
        fun isRowDark(y: Int): Boolean {
            var dark = 0
            val rowOff = y * w
            val step = (w / 24).coerceAtLeast(1)
            var sampled = 0
            var x = 0
            while (x < w) {
                val c = pixels[rowOff + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                if (r < 22 && g < 22 && b < 22) dark++
                sampled++
                x += step
            }
            return sampled > 0 && dark.toFloat() / sampled.toFloat() >= 0.90f
        }
        fun isColDark(x: Int): Boolean {
            var dark = 0
            val step = (h / 24).coerceAtLeast(1)
            var sampled = 0
            var y = 0
            while (y < h) {
                val c = pixels[y * w + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                if (r < 22 && g < 22 && b < 22) dark++
                sampled++
                y += step
            }
            return sampled > 0 && dark.toFloat() / sampled.toFloat() >= 0.90f
        }
        val maxBand = (min(w, h) * 0.24f).toInt().coerceAtLeast(2)
        var topDark = 0
        while (topDark < maxBand && isRowDark(topDark)) topDark++
        var botDark = 0
        while (botDark < maxBand && isRowDark(h - 1 - botDark)) botDark++
        var leftDark = 0
        while (leftDark < maxBand && isColDark(leftDark)) leftDark++
        var rightDark = 0
        while (rightDark < maxBand && isColDark(w - 1 - rightDark)) rightDark++

        val vFraction = (topDark + botDark).toFloat() / h.toFloat()
        val hFraction = (leftDark + rightDark).toFloat() / w.toFloat()
        val vBar = min(topDark, botDark).toFloat() / h.toFloat()
        val hBar = min(leftDark, rightDark).toFloat() / w.toFloat()
        val dominantBar = max(vBar, hBar)
        val totalTrim = if (dominantBar >= 0.04f) max(vFraction, hFraction) else 0f
        if (totalTrim < 0.08f) return 1f
        return (1f / (1f - totalTrim.coerceAtMost(0.32f)) + 0.02f).coerceIn(1.0f, 1.38f)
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
