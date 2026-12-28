package com.example.ui.motion

import androidx.compose.runtime.Immutable

/**
 * Window/root-space rectangular bounds (px) for the shared cover transition
 * between the Mini Player circular artwork and the full Now Playing circular cover.
 */
@Immutable
data class CoverBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val isValid: Boolean
        get() = width > 1f && height > 1f &&
            left.isFinite() && top.isFinite() && width.isFinite() && height.isFinite()

    val centerX: Float get() = left + width * 0.5f
    val centerY: Float get() = top + height * 0.5f
}

/**
 * Linearly interpolates cover bounds from [from] (progress = 0f, Mini Player)
 * to [to] (progress = 1f, Now Playing).
 */
fun lerpCoverBounds(
    from: CoverBounds,
    to: CoverBounds,
    progress: Float
): CoverBounds {
    val t = progress.coerceIn(0f, 1f)
    return CoverBounds(
        left = from.left + (to.left - from.left) * t,
        top = from.top + (to.top - from.top) * t,
        width = from.width + (to.width - from.width) * t,
        height = from.height + (to.height - from.height) * t
    )
}

/**
 * Converts a vertical drag delta (positive = dragging downward to collapse) into
 * an updated Now Playing expansion progress in `0f..1f`.
 */
fun dragDeltaToExpandProgress(
    currentProgress: Float,
    deltaY: Float,
    travelDistancePx: Float
): Float {
    val span = travelDistancePx.coerceAtLeast(1f)
    return (currentProgress - (deltaY / span)).coerceIn(0f, 1f)
}

/**
 * Resolves whether releasing a vertical drag on Now Playing should keep it expanded (`true`)
 * or collapse it back into the Mini Player (`false`).
 */
fun resolveExpandRelease(
    progress: Float,
    velocityY: Float,
    wasExpanded: Boolean
): Boolean {
    if (velocityY >= 750f) return false
    if (velocityY <= -750f) return true
    return if (wasExpanded) {
        progress >= 0.78f
    } else {
        progress >= 0.35f
    }
}

/**
 * Returns `true` when the single flying shared cover should be drawn between
 * Mini Player and Now Playing.
 */
fun shouldShowFlyingCover(
    progress: Float,
    miniBounds: CoverBounds?,
    fullBounds: CoverBounds?,
    animationsEnabled: Boolean
): Boolean {
    if (!animationsEnabled) return false
    if (miniBounds?.isValid != true || fullBounds?.isValid != true) return false
    return progress > 0.005f && progress < 0.965f
}

/**
 * Fades mini-player content out early (fully hidden by 28% expansion) so it never
 * overlaps visibly with the sliding Now Playing sheet or flying cover.
 */
fun miniPlayerContentAlpha(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return (1f - (p / 0.28f)).coerceIn(0f, 1f)
}

/**
 * Round 3 container-expand: fades mini-player content out completely inside the first 30%.
 */
fun miniPlayerExpandAlpha(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return (1f - (p / 0.30f)).coerceIn(0f, 1f)
}

/**
 * Fades Now Playing header, title, seek bar, and controls in late (starts at 52%,
 * full at 94%) so the sliding opaque backdrop and morphing cover lead cleanly.
 */
fun nowPlayingControlsAlpha(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return ((p - 0.52f) / 0.42f).coerceIn(0f, 1f)
}

/**
 * Round 3 container-expand: keeps Now Playing content completely hidden until 30%
 * (zero overlap with mini player), then fades it smoothly in to 1f by 85%.
 */
fun nowPlayingExpandContentAlpha(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return ((p - 0.30f) / 0.55f).coerceIn(0f, 1f)
}

/**
 * Round 3 container-expand: rises Now Playing content softly by [maxRisePx] to 0f
 * as progress advances from 30% to 100%.
 */
fun nowPlayingExpandContentOffsetYPx(progress: Float, maxRisePx: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0.30f) return maxRisePx
    val t = ((p - 0.30f) / 0.70f).coerceIn(0f, 1f)
    val eased = 1f - (1f - t) * (1f - t)
    return maxRisePx * (1f - eased)
}

/**
 * Morphs cover corner radius smoothly from the Mini Player rounded square (`miniRadiusDp`)
 * to the circular Now Playing cover (`fullRadiusDp` = width / 2).
 */
fun morphCoverCornerRadiusDp(
    miniRadiusDp: Float,
    fullRadiusDp: Float,
    progress: Float
): Float {
    val t = progress.coerceIn(0f, 1f)
    return miniRadiusDp + (fullRadiusDp - miniRadiusDp) * t
}

/**
 * Returns the unscaled corner radius in px to draw on a full-size layer scaled down by [scale]
 * so the rendered visual corner radius equals the exact morphed radius between mini & full.
 */
fun adjustedFlyingCornerRadiusPx(
    miniRadiusPx: Float,
    fullWidthPx: Float,
    progress: Float,
    scale: Float
): Float {
    val targetPx = morphCoverCornerRadiusDp(miniRadiusPx, fullWidthPx * 0.5f, progress)
    return if (scale > 0.01f) targetPx / scale else targetPx
}

