package com.example

import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.ui.theme.CleanLightBackground
import com.example.ui.theme.CleanLightDecoration
import com.example.ui.theme.CleanLightInk
import com.example.ui.theme.CleanLightSecondary
import com.example.ui.theme.CleanLightTempoPalette
import com.example.ui.theme.paletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2ThemeAndIconsTest {

    @Test
    fun cleanLightPaletteMatchesExactDesignTokensAndIsFlat() {
        val p = paletteFor(TempoThemeMode.CLEAN_LIGHT, accent = TempoAccentColor.AMBER, systemIsDark = false)
        assertTrue(p.isCleanLight)
        assertTrue(p.isLight)
        assertFalse(p.isLiquidGlass)
        assertEquals(CleanLightBackground, p.background)
        assertEquals(Color(0xFFFFFFFF), p.background)
        assertEquals(CleanLightInk, p.inkPrimary)
        assertEquals(Color(0xFF171C26), p.inkPrimary)
        assertEquals(CleanLightInk, p.darkSurface)
        assertEquals(CleanLightSecondary, p.inkSecondary)
        assertEquals(Color(0xFF6C7689), p.inkSecondary)
        // Small readable text must never use the faint decoration tone
        assertEquals(CleanLightSecondary, p.inkMuted)
        assertEquals(CleanLightDecoration, p.decoration)
        assertEquals(Color(0xFFA4AAB7), p.decoration)
        assertEquals(CleanLightTempoPalette.surface, p.surface)
    }

    @Test
    fun existingThemesRemainAvailableAndDistinct() {
        val modes = TempoThemeMode.entries.toSet()
        assertTrue(TempoThemeMode.DARK in modes)
        assertTrue(TempoThemeMode.LIGHT in modes)
        assertTrue(TempoThemeMode.SYSTEM in modes)
        assertTrue(TempoThemeMode.LIQUID_GLASS in modes)
        assertTrue(TempoThemeMode.CLEAN_LIGHT in modes)

        val dark = paletteFor(TempoThemeMode.DARK, accent = TempoAccentColor.AMBER, systemIsDark = false)
        val light = paletteFor(TempoThemeMode.LIGHT, accent = TempoAccentColor.AMBER, systemIsDark = true)
        val glass = paletteFor(TempoThemeMode.LIQUID_GLASS, accent = TempoAccentColor.AMBER, systemIsDark = false)
        val sysDark = paletteFor(TempoThemeMode.SYSTEM, accent = TempoAccentColor.AMBER, systemIsDark = true)
        val sysLight = paletteFor(TempoThemeMode.SYSTEM, accent = TempoAccentColor.AMBER, systemIsDark = false)

        assertFalse(dark.isLight)
        assertFalse(dark.isCleanLight)
        assertTrue(light.isLight)
        assertFalse(light.isCleanLight)
        assertTrue(glass.isLiquidGlass)
        assertFalse(glass.isCleanLight)
        assertFalse(sysDark.isLight)
        assertTrue(sysLight.isLight)
    }

    @Test
    fun bundledInterFontAndLicenseExist() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fontResId = app.resources.getIdentifier("inter", "font", app.packageName)
        assertNotEquals("R.font.inter must be bundled", 0, fontResId)

        val licenseText = app.assets.open("licenses/OFL-Inter.txt").bufferedReader().use { it.readText() }
        assertTrue("OFL license text must mention SIL Open Font License", licenseText.contains("SIL Open Font License", ignoreCase = true))
        assertTrue("OFL license text must mention Inter", licenseText.contains("Inter", ignoreCase = true))
    }

    @Test
    fun allSolarUiIconDrawablesResolveCleanly() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val expectedDrawables = listOf(
            "ic_ui_add", "ic_ui_add_filled",
            "ic_ui_add_photo_alternate", "ic_ui_add_photo_alternate_filled",
            "ic_ui_album", "ic_ui_album_filled",
            "ic_ui_arrow_back", "ic_ui_arrow_back_filled",
            "ic_ui_arrow_downward", "ic_ui_arrow_downward_filled",
            "ic_ui_arrow_forward", "ic_ui_arrow_forward_filled",
            "ic_ui_arrow_upward", "ic_ui_arrow_upward_filled",
            "ic_ui_aspect_ratio", "ic_ui_aspect_ratio_filled",
            "ic_ui_auto_awesome", "ic_ui_auto_awesome_filled",
            "ic_ui_bedtime", "ic_ui_bedtime_filled",
            "ic_ui_bluetooth_connected", "ic_ui_bluetooth_connected_filled",
            "ic_ui_bluetooth_disabled", "ic_ui_bluetooth_disabled_filled",
            "ic_ui_blur_on", "ic_ui_blur_on_filled",
            "ic_ui_bolt", "ic_ui_bolt_filled",
            "ic_ui_bookmark_add", "ic_ui_bookmark_add_filled",
            "ic_ui_brightness_auto", "ic_ui_brightness_auto_filled",
            "ic_ui_brightness_medium", "ic_ui_brightness_medium_filled",
            "ic_ui_check", "ic_ui_check_filled",
            "ic_ui_check_circle", "ic_ui_check_circle_filled",
            "ic_ui_cleaning_services", "ic_ui_cleaning_services_filled",
            "ic_ui_close", "ic_ui_close_filled",
            "ic_ui_closed_caption", "ic_ui_closed_caption_filled",
            "ic_ui_create_new_folder", "ic_ui_create_new_folder_filled",
            "ic_ui_delete_outline", "ic_ui_delete_outline_filled",
            "ic_ui_delete_sweep", "ic_ui_delete_sweep_filled",
            "ic_ui_edit", "ic_ui_edit_filled",
            "ic_ui_equalizer", "ic_ui_equalizer_filled",
            "ic_ui_favorite", "ic_ui_favorite_border",
            "ic_ui_file_download", "ic_ui_file_download_filled",
            "ic_ui_file_open", "ic_ui_file_open_filled",
            "ic_ui_file_upload", "ic_ui_file_upload_filled",
            "ic_ui_filter_list", "ic_ui_filter_list_filled",
            "ic_ui_folder", "ic_ui_folder_filled",
            "ic_ui_folder_open", "ic_ui_folder_open_filled",
            "ic_ui_forward_10", "ic_ui_forward_10_filled",
            "ic_ui_graphic_eq", "ic_ui_graphic_eq_filled",
            "ic_ui_headphones", "ic_ui_headphones_filled",
            "ic_ui_headset_off", "ic_ui_headset_off_filled",
            "ic_ui_history", "ic_ui_history_filled",
            "ic_ui_image", "ic_ui_image_filled",
            "ic_ui_info", "ic_ui_info_filled",
            "ic_ui_keyboard_arrow_down", "ic_ui_keyboard_arrow_down_filled",
            "ic_ui_keyboard_arrow_right", "ic_ui_keyboard_arrow_right_filled",
            "ic_ui_library_add", "ic_ui_library_add_filled",
            "ic_ui_library_music", "ic_ui_library_music_filled",
            "ic_ui_lock", "ic_ui_lock_filled",
            "ic_ui_lock_open", "ic_ui_lock_open_filled",
            "ic_ui_more_vert", "ic_ui_more_vert_filled",
            "ic_ui_music_note", "ic_ui_music_note_filled",
            "ic_ui_notifications_active", "ic_ui_notifications_active_filled",
            "ic_ui_palette", "ic_ui_palette_filled",
            "ic_ui_pause", "ic_ui_person", "ic_ui_person_filled",
            "ic_ui_picture_in_picture_alt", "ic_ui_picture_in_picture_alt_filled",
            "ic_ui_play_arrow", "ic_ui_play_circle_outline", "ic_ui_play_circle_outline_filled",
            "ic_ui_playlist_add", "ic_ui_playlist_add_filled",
            "ic_ui_playlist_play", "ic_ui_playlist_play_filled",
            "ic_ui_queue_music", "ic_ui_queue_music_filled",
            "ic_ui_radio", "ic_ui_radio_filled",
            "ic_ui_radio_button_checked", "ic_ui_radio_button_checked_filled",
            "ic_ui_radio_button_unchecked", "ic_ui_radio_button_unchecked_filled",
            "ic_ui_refresh", "ic_ui_refresh_filled",
            "ic_ui_remove_circle_outline", "ic_ui_remove_circle_outline_filled",
            "ic_ui_repeat", "ic_ui_repeat_filled",
            "ic_ui_repeat_one", "ic_ui_repeat_one_filled",
            "ic_ui_replay_10", "ic_ui_replay_10_filled",
            "ic_ui_restart_alt", "ic_ui_restart_alt_filled",
            "ic_ui_screen_rotation", "ic_ui_screen_rotation_filled",
            "ic_ui_search", "ic_ui_search_filled",
            "ic_ui_settings", "ic_ui_settings_filled",
            "ic_ui_share", "ic_ui_share_filled",
            "ic_ui_shield", "ic_ui_shield_filled",
            "ic_ui_shuffle", "ic_ui_shuffle_filled",
            "ic_ui_skip_next", "ic_ui_skip_previous",
            "ic_ui_sort", "ic_ui_sort_filled",
            "ic_ui_subtitles", "ic_ui_subtitles_filled",
            "ic_ui_text_fields", "ic_ui_text_fields_filled",
            "ic_ui_usb", "ic_ui_usb_filled",
            "ic_ui_vibration", "ic_ui_vibration_filled",
            "ic_ui_video_library", "ic_ui_video_library_filled",
            "ic_ui_videocam", "ic_ui_videocam_filled",
            "ic_ui_volume_up", "ic_ui_volume_up_filled"
        )
        assertEquals(164, expectedDrawables.size)
        val missing = expectedDrawables.filter { name ->
            app.resources.getIdentifier(name, "drawable", app.packageName) == 0
        }
        assertTrue("Missing Solar UI drawables: $missing", missing.isEmpty())
    }
}
