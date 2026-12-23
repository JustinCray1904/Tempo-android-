package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.local.AppPreferences
import com.example.data.model.AnimationIntensity
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.data.model.formatFileSize
import com.example.ui.components.AnimatedMoonIcon
import com.example.ui.components.AnimatedSunIcon
import com.example.ui.components.SlidingCapsuleControl
import com.example.ui.components.SunMoonSliderToggle
import com.example.ui.components.TempoSectionHeader
import com.example.ui.components.TempoStatusBadge
import com.example.ui.icons.TempoIcons
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle

/**
 * Dedicated Apple-style grouped inset Settings screen featuring:
 * - Three switchable themes: Dark, Light, and Apple Liquid Glass
 * - Highlighted Performance Mode master toggle + animation controls
 * - Fixed vertical Column layout inside SettingsCard (no overlapping rows!)
 */
@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    cacheSizeBytes: Long,
    trackCount: Int,
    videoCount: Int,
    bottomContentPadding: Dp,
    onSetThemeMode: (TempoThemeMode) -> Unit,
    onSetAccentColor: (TempoAccentColor) -> Unit,
    onSetPerformanceMode: (Boolean) -> Unit,
    onSetAnimationIntensity: (AnimationIntensity) -> Unit,
    onSetAmbientGlow: (Boolean) -> Unit,
    onSetLiveVisualizer: (Boolean) -> Unit,
    onSetHaptics: (Boolean) -> Unit,
    onSetGapless: (Boolean) -> Unit,
    onSetCrossfadeSeconds: (Int) -> Unit,
    onSetPeakLimiter: (Boolean) -> Unit,
    onSetResumeLastPosition: (Boolean) -> Unit,
    onSetAudioModStayOn: (Boolean) -> Unit,
    onResetAudioMod: () -> Unit,
    onRescanMusic: () -> Unit,
    onImportMusicFolder: () -> Unit,
    onImportMusicFiles: () -> Unit,
    onAddVideos: () -> Unit,
    onClearCache: () -> Unit,
    onReplayTutorial: () -> Unit,
    onSetLoudnessNormalization: (Boolean) -> Unit,
    onSetContextAwareAudioMod: (Boolean) -> Unit,
    onSetSmartCrossfade: (Boolean) -> Unit,
    onSetTrueShuffle: (Boolean) -> Unit,
    onSetDjFlow: (Boolean) -> Unit,
    onPickCustomBackground: () -> Unit = {},
    onClearCustomBackground: () -> Unit = {},
    onSetCustomBackgroundBlur: (Float) -> Unit = {},
    scannerStatusText: String = "",
    audioOutputLabel: String = "Speaker"
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Settings", style = MaterialTheme.typography.displaySmall, color = palette.inkPrimary)
                Text(
                    text = if (prefs.performanceModeEnabled) "Performance Mode active"
                    else "${prefs.themeMode.label} • ${prefs.animationIntensity.label} motion",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (prefs.performanceModeEnabled) palette.secondary else palette.inkMuted
                )
            }
            TempoStatusBadge(
                label = if (prefs.performanceModeEnabled) "ECO 60+" else "FLUID",
                accentColor = if (prefs.performanceModeEnabled) palette.secondary else palette.primary,
                containerColor = if (prefs.performanceModeEnabled) palette.secondaryContainer else palette.primaryContainer
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = bottomContentPadding
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Appearance / Four Themes Card (Sun Light, Moon Dark, System, Apple Liquid Glass)
            item(key = "theme_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("Appearance & Theme")
                    SettingsCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SunMoonSliderToggle(
                                selectedMode = prefs.themeMode,
                                onSlideToDark = { onSetThemeMode(TempoThemeMode.DARK) },
                                onSlideToLight = { onSetThemeMode(TempoThemeMode.LIGHT) },
                                modifier = Modifier.testTag("settings_sun_moon_slider")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ThemePreviewTile(
                                    mode = TempoThemeMode.SYSTEM,
                                    selected = prefs.themeMode == TempoThemeMode.SYSTEM,
                                    onClick = {
                                        motion.confirm(haptics)
                                        onSetThemeMode(TempoThemeMode.SYSTEM)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                ThemePreviewTile(
                                    mode = TempoThemeMode.LIQUID_GLASS,
                                    selected = prefs.themeMode == TempoThemeMode.LIQUID_GLASS,
                                    onClick = {
                                        motion.confirm(haptics)
                                        onSetThemeMode(TempoThemeMode.LIQUID_GLASS)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        SettingsDivider()
                        // Accent Color Picker
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Accent Color",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.inkPrimary
                                )
                                Text(
                                    text = prefs.accentColor.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.primary
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TempoAccentColor.entries.forEach { accentOption ->
                                    val swatchColor = Color(
                                        if (palette.isLight) accentOption.lightPrimaryHex
                                        else accentOption.darkPrimaryHex
                                    )
                                    val isSelected = prefs.accentColor == accentOption
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                motion.tick(haptics)
                                                onSetAccentColor(accentOption)
                                            }
                                            .testTag("accent_option_${accentOption.name.lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(if (isSelected) 38.dp else 34.dp)
                                                .clip(CircleShape)
                                                .border(
                                                    width = if (isSelected) 2.dp else 0.dp,
                                                    color = if (isSelected) palette.inkPrimary else Color.Transparent,
                                                    shape = CircleShape
                                                )
                                                .padding(if (isSelected) 3.dp else 0.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "${accentOption.label} selected",
                                                    tint = if (palette.isLight) Color.White else Color(accentOption.darkOnPrimaryHex),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        SettingsDivider()
                        // Custom Whole-App Background Image + Min-Blur Slider
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = if (prefs.customBackgroundUri != null) palette.primary else palette.inkSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Custom Background",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.inkPrimary
                                    )
                                    Text(
                                        text = if (prefs.customBackgroundUri != null) {
                                            "Active across app • Now Playing keeps song artwork"
                                        } else {
                                            "Uses playing song colors across the whole app"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.inkMuted
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    onClick = onPickCustomBackground,
                                    shape = RoundedCornerShape(12.dp),
                                    color = palette.primaryContainer,
                                    border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .testTag("settings_pick_custom_bg_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (prefs.customBackgroundUri != null) "Change Image" else "Choose Image",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.primary
                                        )
                                    }
                                }
                                if (prefs.customBackgroundUri != null) {
                                    Surface(
                                        onClick = onClearCustomBackground,
                                        shape = RoundedCornerShape(12.dp),
                                        color = palette.surfaceHigh,
                                        border = BorderStroke(1.dp, palette.border),
                                        modifier = Modifier
                                            .height(44.dp)
                                            .testTag("settings_clear_custom_bg_button")
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Clear",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = palette.inkSecondary
                                            )
                                        }
                                    }
                                }
                            }
                            if (prefs.customBackgroundUri != null) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Background Blur",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.inkPrimary
                                    )
                                    Text(
                                        text = "${prefs.customBackgroundBlur.toInt()}dp (min ${AppPreferences.MIN_CUSTOM_BG_BLUR.toInt()})",
                                        style = MonoBadgeStyle,
                                        color = palette.primary
                                    )
                                }
                                Slider(
                                    value = prefs.customBackgroundBlur.coerceIn(
                                        AppPreferences.MIN_CUSTOM_BG_BLUR,
                                        AppPreferences.MAX_CUSTOM_BG_BLUR
                                    ),
                                    onValueChange = { onSetCustomBackgroundBlur(it) },
                                    valueRange = AppPreferences.MIN_CUSTOM_BG_BLUR..AppPreferences.MAX_CUSTOM_BG_BLUR,
                                    colors = SliderDefaults.colors(
                                        thumbColor = palette.inkPrimary,
                                        activeTrackColor = palette.primary,
                                        inactiveTrackColor = palette.surfaceHigh
                                    ),
                                    modifier = Modifier.testTag("settings_custom_bg_blur_slider")
                                )
                            }
                        }
                    }
                }
            }

            // Highlighted Performance Mode card (refined frosted glass tint, never loud solid flood)
            item(key = "perf_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("Performance & Animations")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                palette.cardSurfaceBrush(
                                    accentTint = if (prefs.performanceModeEnabled) palette.secondary else null
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = palette.cardBorderBrush(
                                    if (prefs.performanceModeEnabled) palette.secondary else null
                                ),
                                shape = RoundedCornerShape(22.dp)
                            )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SettingsToggleRow(
                                icon = Icons.Rounded.Bolt,
                                iconTint = if (prefs.performanceModeEnabled) palette.secondary else palette.primary,
                                title = "Performance Mode",
                                subtitle = "Turns off ambient mesh glows, live visualizer, and heavy spring passes for smoother speed & battery life.",
                                checked = prefs.performanceModeEnabled,
                                accentColor = palette.secondary,
                                onCheckedChange = {
                                    motion.confirm(haptics)
                                    onSetPerformanceMode(it)
                                },
                                testTag = "settings_performance_mode_switch"
                            )
                            SettingsDivider()

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Animation Intensity",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (prefs.performanceModeEnabled) palette.inkMuted else palette.inkPrimary
                                    )
                                    Text(
                                        text = if (prefs.performanceModeEnabled) "Overridden" else prefs.animationIntensity.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (prefs.performanceModeEnabled) palette.secondary else palette.inkSecondary
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                SlidingCapsuleControl(
                                    options = AnimationIntensity.entries.map { it.label },
                                    selectedIndex = AnimationIntensity.entries.indexOf(prefs.animationIntensity),
                                    onSelect = { idx ->
                                        if (!prefs.performanceModeEnabled) {
                                            onSetAnimationIntensity(AnimationIntensity.entries[idx])
                                        }
                                    },
                                    accentColor = palette.primary,
                                    containerColor = palette.background.copy(alpha = if (palette.isLiquidGlass) 0.35f else 0.7f),
                                    activePillColor = palette.surfaceHigh,
                                    testTagPrefix = "anim_intensity"
                                )
                            }

                            SettingsDivider()
                            SettingsToggleRow(
                                icon = Icons.Rounded.AutoAwesome,
                                iconTint = palette.primary,
                                title = "Ambient Album Art Glow",
                                subtitle = "Soft drifting color wash behind Now Playing",
                                checked = prefs.ambientGlowEnabled && !prefs.performanceModeEnabled,
                                enabled = !prefs.performanceModeEnabled,
                                onCheckedChange = onSetAmbientGlow
                            )
                            SettingsDivider()
                            SettingsToggleRow(
                                icon = Icons.Rounded.GraphicEq,
                                iconTint = palette.primary,
                                title = "Live Audio Visualizer",
                                subtitle = "Reactive waveform ribbon in Audio Mod",
                                checked = prefs.liveVisualizerEnabled && !prefs.performanceModeEnabled,
                                enabled = !prefs.performanceModeEnabled,
                                onCheckedChange = onSetLiveVisualizer
                            )
                            SettingsDivider()
                            SettingsToggleRow(
                                icon = Icons.Rounded.Vibration,
                                iconTint = palette.inkSecondary,
                                title = "Haptic Feedback",
                                subtitle = "Precision taps on presets, toggles & scrub",
                                checked = prefs.hapticsEnabled,
                                onCheckedChange = onSetHaptics
                            )
                        }
                    }
                }
            }

            // Playback & Crossfade
            item(key = "playback_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("Playback & Transitions")
                    SettingsCard {
                        SettingsToggleRow(
                            icon = TempoIcons.CrossfadeOverlap,
                            iconTint = palette.primary,
                            title = "Gapless Playback",
                            subtitle = "Zero silence between back-to-back tracks",
                            checked = prefs.crossfadeSeconds == 0 && prefs.gaplessEnabled,
                            onCheckedChange = onSetGapless,
                            testTag = "settings_gapless_switch"
                        )
                        SettingsDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Crossfade Duration", style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
                                Text(
                                    text = if (prefs.crossfadeSeconds == 0) "Off (Gapless)" else "${prefs.crossfadeSeconds}s blend",
                                    style = MonoBadgeStyle,
                                    color = if (prefs.crossfadeSeconds > 0) palette.secondary else palette.inkMuted
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Dual-deck equal-power transition between songs (disabled for video).",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.inkMuted
                            )
                            Slider(
                                value = prefs.crossfadeSeconds.toFloat(),
                                onValueChange = { onSetCrossfadeSeconds(it.toInt()) },
                                valueRange = 0f..12f,
                                steps = 11,
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.inkPrimary,
                                    activeTrackColor = palette.secondary,
                                    inactiveTrackColor = palette.surfaceHigh
                                ),
                                modifier = Modifier.testTag("settings_crossfade_slider")
                            )
                        }
                        SettingsDivider()
                        SettingsToggleRow(
                            icon = Icons.Rounded.Shield,
                            iconTint = palette.primary,
                            title = "Soft-Knee Peak Limiter",
                            subtitle = "Prevents clipping on Bass Boost & Reverb",
                            checked = prefs.peakLimiterEnabled,
                            onCheckedChange = onSetPeakLimiter
                        )
                        SettingsDivider()
                        SettingsToggleRow(
                            icon = Icons.Rounded.History,
                            iconTint = palette.inkSecondary,
                            title = "Resume Last Position",
                            subtitle = "Remember where you stopped listening",
                            checked = prefs.resumeLastPosition,
                            onCheckedChange = onSetResumeLastPosition
                        )
                    }
                }
            }

            // Audio Mod Defaults (Tape Mode only — Independent tab removed!)
            item(key = "audiomod_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("Audio Mod Defaults")
                    SettingsCard {
                        SettingsToggleRow(
                            icon = TempoIcons.AudioModWave,
                            iconTint = palette.primary,
                            title = "Stay On Across Songs",
                            subtitle = "Saved & built-in presets persist across restarts",
                            checked = prefs.audioModStayOn,
                            onCheckedChange = onSetAudioModStayOn
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.RestartAlt,
                            iconTint = palette.inkSecondary,
                            title = "Reset Audio Mod to Flat",
                            subtitle = "Clears any unsaved tweaks immediately",
                            onClick = onResetAudioMod
                        )
                    }
                }
            }

            // Smart Audio & Offline Intelligence
            item(key = "smart_intelligence_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("Smart Offline Intelligence")
                    SettingsCard {
                        SettingsToggleRow(
                            icon = Icons.Rounded.GraphicEq,
                            iconTint = palette.primary,
                            title = "Loudness Normalization",
                            subtitle = "Smooths per-track volume safely within ±6 dB",
                            checked = prefs.loudnessNormalizationEnabled,
                            onCheckedChange = onSetLoudnessNormalization,
                            testTag = "settings_loudness_norm_switch"
                        )
                        SettingsDivider()
                        SettingsToggleRow(
                            icon = TempoIcons.CrossfadeOverlap,
                            iconTint = palette.secondary,
                            title = "Smart Gapless / Crossfade",
                            subtitle = "Dead-quiet outros finish naturally; loud edges blend",
                            checked = prefs.smartCrossfadeEnabled,
                            onCheckedChange = onSetSmartCrossfade,
                            testTag = "settings_smart_crossfade_switch"
                        )
                        SettingsDivider()
                        SettingsToggleRow(
                            icon = Icons.Rounded.AutoAwesome,
                            iconTint = palette.primary,
                            title = "Context-Aware Audio Mod",
                            subtitle = "Subtle hints for $audioOutputLabel, folders & Battery Saver",
                            checked = prefs.contextAwareAudioModEnabled,
                            onCheckedChange = onSetContextAwareAudioMod,
                            testTag = "settings_context_audiomod_switch"
                        )
                        SettingsDivider()
                        SettingsToggleRow(
                            icon = Icons.Rounded.Refresh,
                            iconTint = palette.primary,
                            title = "True Shuffle (Anti-Clump)",
                            subtitle = "Pushes recent artists back so they never clump",
                            checked = prefs.trueShuffleEnabled,
                            onCheckedChange = onSetTrueShuffle,
                            testTag = "settings_true_shuffle_switch"
                        )
                        SettingsDivider()
                        SettingsToggleRow(
                            icon = Icons.Rounded.Bolt,
                            iconTint = palette.secondary,
                            title = "DJ Flow (Harmonic Queue)",
                            subtitle = "Matches Camelot keys & BPM (±8%) for smooth sets",
                            checked = prefs.djFlowEnabled,
                            onCheckedChange = onSetDjFlow,
                            testTag = "settings_dj_flow_switch"
                        )
                        if (scannerStatusText.isNotBlank()) {
                            SettingsDivider()
                            SettingsActionRow(
                                icon = Icons.Rounded.Shield,
                                iconTint = palette.inkSecondary,
                                title = "Battery-Paced Content Index",
                                subtitle = scannerStatusText,
                                onClick = onRescanMusic
                            )
                        }
                    }
                }
            }

            // Library & Storage
            item(key = "library_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("Library & Storage")
                    SettingsCard {
                        SettingsActionRow(
                            icon = Icons.Rounded.Refresh,
                            iconTint = palette.primary,
                            title = "Rescan Device Music",
                            subtitle = "$trackCount local songs indexed",
                            onClick = onRescanMusic
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.FolderOpen,
                            iconTint = palette.inkSecondary,
                            title = "Import Music Folder",
                            subtitle = "Zero-permission folder access",
                            onClick = onImportMusicFolder
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.LibraryMusic,
                            iconTint = palette.inkSecondary,
                            title = "Import Audio Files",
                            subtitle = "Pick MP3, FLAC, M4A, WAV, OGG or Opus",
                            onClick = onImportMusicFiles
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.VideoLibrary,
                            iconTint = palette.secondary,
                            title = "Add Local Videos",
                            subtitle = "$videoCount videos saved in library",
                            onClick = onAddVideos
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.CleaningServices,
                            iconTint = palette.inkSecondary,
                            title = "Clear Artwork Cache",
                            subtitle = "Using ${formatFileSize(cacheSizeBytes)}",
                            onClick = onClearCache
                        )
                    }
                }
            }

            // About Tempo
            item(key = "about_section") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TempoSectionHeader("About Tempo")
                    SettingsCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Info, null, tint = palette.primary, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Tempo Studio v1.0", style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
                                Text(
                                    "100% offline-first • Media3 dual-deck crossfade • Live single-pipeline DSP • No ads or accounts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkSecondary
                                )
                            }
                        }
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.PlayCircleOutline,
                            iconTint = palette.primary,
                            title = "Replay Intro Tutorial",
                            subtitle = "View the Tempo quick-start walkthrough",
                            onClick = onReplayTutorial
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewTile(
    mode: TempoThemeMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current

    val previewBrush = when (mode) {
        TempoThemeMode.DARK -> Brush.linearGradient(listOf(Color(0xFF0A0A0F), Color(0xFF1E2235)))
        TempoThemeMode.LIGHT -> Brush.linearGradient(listOf(Color(0xFFFFFBF2), Color(0xFFECEFF6)))
        TempoThemeMode.SYSTEM -> Brush.linearGradient(listOf(Color(0xFFF6F7FB), Color(0xFF181B26)))
        TempoThemeMode.LIQUID_GLASS -> Brush.linearGradient(
            listOf(Color(0xFF9EA8FF), Color(0xFFB195EC), Color(0xFFF0A6D6))
        )
    }
    val labelText = when (mode) {
        TempoThemeMode.LIGHT -> "Light"
        TempoThemeMode.DARK -> "Dark"
        TempoThemeMode.SYSTEM -> "System"
        TempoThemeMode.LIQUID_GLASS -> "Glass"
    }

    Column(
        modifier = modifier
            .tempoPressScale(targetScale = 0.95f)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.35f))
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) palette.primary else palette.border,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(10.dp)
            .testTag("theme_option_${mode.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(previewBrush)
                .border(
                    1.dp,
                    if (mode == TempoThemeMode.LIQUID_GLASS) Color.White.copy(alpha = 0.45f)
                    else Color.White.copy(alpha = 0.12f),
                    RoundedCornerShape(10.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            when (mode) {
                TempoThemeMode.LIGHT -> AnimatedSunIcon(
                    isSelected = selected,
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.size(30.dp)
                )
                TempoThemeMode.DARK -> AnimatedMoonIcon(
                    isSelected = selected,
                    tint = if (selected) palette.primary else Color(0xFFE2E8F0),
                    modifier = Modifier.size(28.dp)
                )
                TempoThemeMode.SYSTEM -> Icon(
                    imageVector = Icons.Rounded.BrightnessAuto,
                    contentDescription = "System theme",
                    tint = if (selected) palette.primary else Color(0xFFCBD5E1),
                    modifier = Modifier.size(24.dp)
                )
                TempoThemeMode.LIQUID_GLASS -> Icon(
                    imageVector = Icons.Rounded.BlurOn,
                    contentDescription = "Liquid Glass theme",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(palette.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = palette.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) palette.primary else palette.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * CRITICAL FIX: Surface behaves like a Box, so wrap its children in a Column
 * so rows inside grouped settings cards stack vertically instead of overlapping.
 */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalTempoPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.cardSurfaceBrush())
            .border(1.dp, palette.cardBorderBrush(), RoundedCornerShape(22.dp))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun SettingsDivider() {
    val palette = LocalTempoPalette.current
    HorizontalDivider(
        color = palette.borderSubtle,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    accentColor: Color = LocalTempoPalette.current.primary,
    testTag: String? = null
) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) iconTint else palette.inkMuted,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) palette.inkPrimary else palette.inkMuted
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onPrimary,
                checkedTrackColor = accentColor,
                uncheckedTrackColor = palette.surfaceHigh,
                uncheckedBorderColor = palette.border
            ),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
        }
    }
}
