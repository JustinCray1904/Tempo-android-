package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.CoverPalette
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4ContrastAndShapesTest {

    private val testBackgrounds = listOf(
        "very_light" to Color(0xFFF5F7FA),
        "very_dark" to Color(0xFF0D0F14),
        "vivid_red" to Color(0xFFE53935),
        "bright_yellow" to Color(0xFFFDD835),
        "deep_blue" to Color(0xFF1E88E5),
        "bright_pink" to Color(0xFFFF6B8A)
    )

    @Test
    fun ensureContrast_textMeetsWcagAA_acrossAllCoverBackgrounds() {
        val preferredInks = listOf(
            Color.White,
            Color.Black,
            Color(0xFFE53935),
            Color(0xFFFDD835),
            Color(0xFF605EA0),
            Color(0xFF888A99)
        )
        for ((bgName, bg) in testBackgrounds) {
            for (preferred in preferredInks) {
                val adjusted = CoverPalette.ensureContrast(preferred, bg, 4.5)
                val ratio = CoverPalette.contrastRatio(adjusted, bg)
                assertTrue(
                    "Text contrast on $bgName with preferred=$preferred was $ratio (< 4.5)",
                    ratio >= 4.5
                )
            }
        }
    }

    @Test
    fun ensureContrast_iconsMeet3To1_acrossAllCoverBackgrounds() {
        val preferredIcons = listOf(
            Color.White.copy(alpha = 0.7f),
            Color(0xFF222222),
            Color(0xFFA5F3FC),
            Color(0xFFE53935)
        )
        for ((bgName, bg) in testBackgrounds) {
            for (preferred in preferredIcons) {
                val fg = CoverPalette.compositeOver(preferred, bg)
                val adjusted = CoverPalette.ensureContrast(fg, bg, 3.0)
                val ratio = CoverPalette.contrastRatio(adjusted, bg)
                assertTrue(
                    "Icon contrast on $bgName with preferred=$preferred was $ratio (< 3.0)",
                    ratio >= 3.0
                )
            }
        }
    }

    @Test
    fun compositeOver_blendsTranslucentHighlightCorrectly() {
        val black = Color(0xFF000000)
        val whiteHalf = Color(0x80FFFFFF)
        val result = CoverPalette.compositeOver(whiteHalf, black)
        assertTrue(result.red in 0.49f..0.51f)
        assertTrue(result.green in 0.49f..0.51f)
        assertTrue(result.blue in 0.49f..0.51f)
        assertTrue(result.alpha >= 0.99f)
    }
}
