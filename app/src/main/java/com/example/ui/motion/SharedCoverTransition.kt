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
    return progress > 0.005f && progress < 0.995f
}
