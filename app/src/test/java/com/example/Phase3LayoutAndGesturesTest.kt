package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.data.model.Track
import com.example.ui.components.MiniPlayerSwipeAction
import com.example.ui.components.filterDetailTracks
import com.example.ui.components.formatTrackNumber
import com.example.ui.components.moveListItem
import com.example.ui.components.resolveMiniPlayerSwipe
import com.example.ui.theme.ArtworkPalette
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.paletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3LayoutAndGesturesTest {

    @Test
    fun formatTrackNumberPadsSingleDigits() {
        assertEquals("01", formatTrackNumber(0))
        assertEquals("02", formatTrackNumber(1))
        assertEquals("09", formatTrackNumber(8))
        assertEquals("10", formatTrackNumber(9))
        assertEquals("25", formatTrackNumber(24))
        assertEquals("100", formatTrackNumber(99))
        assertEquals("01", formatTrackNumber(-3))
    }

    @Test
    fun resolveMiniPlayerSwipeHandlesDirectionsAndThreshold() {
        assertEquals(MiniPlayerSwipeAction.NONE, resolveMiniPlayerSwipe(0f, 120f))
        assertEquals(MiniPlayerSwipeAction.NONE, resolveMiniPlayerSwipe(-80f, 120f))
        assertEquals(MiniPlayerSwipeAction.NONE, resolveMiniPlayerSwipe(80f, 120f))
        assertEquals(MiniPlayerSwipeAction.NEXT, resolveMiniPlayerSwipe(-120f, 120f))
        assertEquals(MiniPlayerSwipeAction.NEXT, resolveMiniPlayerSwipe(-220f, 120f))
        assertEquals(MiniPlayerSwipeAction.PREVIOUS, resolveMiniPlayerSwipe(120f, 120f))
        assertEquals(MiniPlayerSwipeAction.PREVIOUS, resolveMiniPlayerSwipe(220f, 120f))
        assertEquals(MiniPlayerSwipeAction.NONE, resolveMiniPlayerSwipe(-200f, 0f))
    }

    @Test
    fun filterDetailTracksMatchesTitleArtistAndAlbumPreservingOrder() {
        val t1 = Track(id = "1", uri = "u1", title = "Unsayable", artist = "Brambles", album = "Charcoal")
        val t2 = Track(id = "2", uri = "u2", title = "Salt Photographs", artist = "Brambles", album = "Charcoal")
        val t3 = Track(id = "3", uri = "u3", title = "Night Drive", artist = "Rival Consoles", album = "Persona")
        val all = listOf(t1, t2, t3)

        assertEquals(all, filterDetailTracks(all, ""))
        assertEquals(all, filterDetailTracks(all, "   "))
        assertEquals(listOf(t2), filterDetailTracks(all, "salt"))
        assertEquals(listOf(t1, t2), filterDetailTracks(all, "BRAMBLES"))
        assertEquals(listOf(t3), filterDetailTracks(all, "persona"))
        assertTrue(filterDetailTracks(all, "nonexistent").isEmpty())
    }

    @Test
    fun moveListItemReordersSafely() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "a", "c", "d"), moveListItem(items, 0, 1))
        assertEquals(listOf("a", "c", "d", "b"), moveListItem(items, 1, 3))
        assertEquals(listOf("d", "a", "b", "c"), moveListItem(items, 3, 0))
        assertSame(items, moveListItem(items, 1, 1))
        assertSame(items, moveListItem(items, -1, 1))
        assertSame(items, moveListItem(items, 1, 4))
    }

    @Test
    fun darkLightAndGlassPullCoverAccents() {
        val cover = ArtworkPalette(
            primary = Color(0xFF34D399),
            secondary = Color(0xFF60A5FA),
            glow = Color(0xFF34D399),
            shadow = Color(0xFF011B14),
            backdropTop = Color(0xFF064E3B),
            backdropBottom = Color(0xFF022C22),
            isMonochrome = false
        )

        val darkWithCover = paletteFor(
            mode = TempoThemeMode.DARK,
            accent = TempoAccentColor.AMBER,
            systemIsDark = true,
            artworkPalette = cover,
            hasCustomBackground = false
        )
        assertEquals(cover.primary, darkWithCover.primary)
        assertEquals(cover.secondary, darkWithCover.primaryHighlight)

        val darkWithCustomBg = paletteFor(
            mode = TempoThemeMode.DARK,
            accent = TempoAccentColor.AMBER,
            systemIsDark = true,
            artworkPalette = cover,
            hasCustomBackground = true
        )
        assertNotEquals(cover.primary, darkWithCustomBg.primary)

        val darkMonochrome = paletteFor(
            mode = TempoThemeMode.DARK,
            accent = TempoAccentColor.AMBER,
            systemIsDark = true,
            artworkPalette = cover.copy(isMonochrome = true),
            hasCustomBackground = false
        )
        assertNotEquals(cover.primary, darkMonochrome.primary)

        val glassWithCover = paletteFor(
            mode = TempoThemeMode.LIQUID_GLASS,
            accent = TempoAccentColor.AMBER,
            systemIsDark = true,
            artworkPalette = cover,
            hasCustomBackground = false
        )
        assertEquals(cover.primary, glassWithCover.primary)
        assertEquals(cover.secondary, glassWithCover.primaryHighlight)

        val lightDefault = paletteFor(
            mode = TempoThemeMode.LIGHT,
            accent = TempoAccentColor.AMBER,
            systemIsDark = false,
            artworkPalette = null,
            hasCustomBackground = false
        )
        val lightWithCover = paletteFor(
            mode = TempoThemeMode.LIGHT,
            accent = TempoAccentColor.AMBER,
            systemIsDark = false,
            artworkPalette = cover,
            hasCustomBackground = false
        )
        assertNotEquals(lightDefault.primary, lightWithCover.primary)
        assertTrue(
            "Light cover accent must maintain >= 4.5:1 contrast on white surface",
            CoverPalette.contrastRatio(lightWithCover.primary, lightWithCover.surface) >= 4.5
        )
    }

    @Test
    fun everyThemeDefinesContrastingDarkMiniPlayerTokens() {
        for (mode in TempoThemeMode.entries) {
            val palette = paletteFor(mode, accent = TempoAccentColor.AMBER, systemIsDark = mode == TempoThemeMode.DARK)
            assertNotEquals("darkSurface and onDarkSurface must contrast in $mode", palette.darkSurface, palette.onDarkSurface)
        }
    }
}
