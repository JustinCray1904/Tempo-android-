package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Track
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.theme.LocalTempoPalette

/**
 * Formats a 0-based track row index as a zero-padded two-digit number ("01", "09", "12", "100").
 */
fun formatTrackNumber(zeroBasedIndex: Int): String {
    val number = (zeroBasedIndex + 1).coerceAtLeast(1)
    return if (number < 10) "0$number" else number.toString()
}

/**
 * Outcome of a horizontal swipe gesture on the Mini Player bar.
 */
enum class MiniPlayerSwipeAction {
    NONE,
    NEXT,
    PREVIOUS
}

/**
 * Resolves a horizontal drag distance (in px) on the mini player into a skip action.
 * Swiping left (negative delta) skips to the next track; swiping right skips to previous.
 */
fun resolveMiniPlayerSwipe(
    dragOffsetPx: Float,
    thresholdPx: Float
): MiniPlayerSwipeAction {
    if (thresholdPx <= 0f) return MiniPlayerSwipeAction.NONE
    return when {
        dragOffsetPx <= -thresholdPx -> MiniPlayerSwipeAction.NEXT
        dragOffsetPx >= thresholdPx -> MiniPlayerSwipeAction.PREVIOUS
        else -> MiniPlayerSwipeAction.NONE
    }
}

/**
 * Filters a track list inside an album, artist, or playlist detail screen by query.
 * Preserves original order and ignores case/leading-trailing whitespace.
 */
fun filterDetailTracks(tracks: List<Track>, query: String): List<Track> {
    val clean = query.trim()
    if (clean.isEmpty()) return tracks
    return tracks.filter { track ->
        track.title.contains(clean, ignoreCase = true) ||
            track.artist.contains(clean, ignoreCase = true) ||
            track.album.contains(clean, ignoreCase = true)
    }
}

/**
 * Moves an item within a list from [fromIndex] to [toIndex].
 * Returns the original list instance when indices are invalid or identical.
 */
fun <T> moveListItem(items: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex == toIndex) return items
    if (fromIndex !in items.indices || toIndex !in items.indices) return items
    val copy = items.toMutableList()
    val moved = copy.removeAt(fromIndex)
    copy.add(toIndex, moved)
    return copy
}

/**
 * Clean text tabs with a smooth sliding underline indicator.
 * Tracks [pagePosition] (e.g., pagerState.currentPage + pagerState.currentPageOffsetFraction)
 * continuously during horizontal pager swipes.
 */
@Composable
fun SlidingUnderlineTabs(
    options: List<String>,
    selectedIndex: Int,
    pagePosition: Float = selectedIndex.toFloat(),
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "music_tab"
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val count = options.size.coerceAtLeast(1)
    val clampedPosition = pagePosition.coerceIn(0f, (count - 1).toFloat())

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) palette.inkPrimary else palette.inkSecondary,
                    animationSpec = tween(durationMillis = motion.tabTransitionDurationMs.coerceAtMost(200)),
                    label = "underline_tab_color_$index"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!selected) {
                                motion.tick(haptics)
                                onSelect(index)
                            }
                        }
                        .testTag("${testTagPrefix}_${label.lowercase().replace(' ', '_')}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
        ) {
            val tabWidth = maxWidth / count
            val indicatorWidth = (tabWidth * 0.42f).coerceAtLeast(36.dp)
            val centerOffset = (tabWidth - indicatorWidth) / 2f
            val indicatorOffset = (tabWidth * clampedPosition) + centerOffset

            HorizontalDivider(
                thickness = 1.dp,
                color = palette.borderSubtle,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(indicatorWidth)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.primary)
                    .align(Alignment.BottomStart)
            )
        }
    }
}
