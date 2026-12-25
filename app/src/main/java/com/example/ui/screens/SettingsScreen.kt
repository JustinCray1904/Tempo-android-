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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.local.AppPreferences
import com.example.data.model.AnimationIntensity
import com.example.data.model.EqualizerParams
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.data.model.formatFileSize
import com.example.ui.components.AnimatedMoonIcon
import com.example.ui.components.AnimatedSunIcon
import com.example.ui.components.SlidingCapsuleControl
import com.example.ui.components.SunMoonSliderToggle
import com.example.ui.components.TempoStatusBadge
import com.example.ui.icons.TempoIcons
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.LocalTempoPalette
import kotlin.math.roundToInt

/**
 * Clean, Samsung-Music-inspired grouped card Settings layout featuring:
 * - Grouped rounded cards (`RoundedCornerShape(22.dp)`) with outside section labels
 * - Centered accent value readouts over sliders
 * - 5-band Equalizer row, Visualizer Beat Strength slider, 0dp-min Custom Background Blur
 * - Persistent Video SAF Folders management
 */
@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    cacheSizeBytes: Long,
    trackCount: Int,
    videoCount: Int,
    bottomContentPadding: Dp,
    equalizer: EqualizerParams = prefs.equalizer,
    visualizerStrength: Float = prefs.visualizerStrength,
    savedAudioFolders: List<Pair<String, String>> = emptyList(),
    savedVideoFolders: List<Pair<String, String>> = emptyList(),
    onSetThemeMode: (TempoThemeMode) -> Unit,
    onSetAccentColor: (TempoAccentColor) -> Unit,
    onSetPerformanceMode: (Boolean) -> Unit,
    onSetAnimationIntensity: (AnimationIntensity) -> Unit,
    onSetAmbientGlow: (Boolean) -> Unit,
    onSetLiveVisualizer: (Boolean) -> Unit,
    onSetVisualizerStrength: (Float) -> Unit = {},
    onSetHaptics: (Boolean) -> Unit,
    onSetCrossfadeSeconds: (Int) -> Unit,
    onSetPeakLimiter: (Boolean) -> Unit,
    onSetResumeLastPosition: (Boolean) -> Unit,
    onSetAudioModStayOn: (Boolean) -> Unit,
    onResetAudioMod: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onRescanMusic: () -> Unit,
    onImportMusicFolder: () -> Unit,
    onRemoveAudioFolder: (String) -> Unit = {},
    onImportMusicFiles: () -> Unit,
    onAddVideoFolder: () -> Unit = {},
    onRemoveVideoFolder: (String) -> Unit = {},
    onAddVideos: () -> Unit,
    onClearCache: () -> Unit,
    onClearFetchedLyrics: () -> Unit = {},
    onClearFetchedCovers: () -> Unit = {},
    onSetYoutubeCoverFallback: (Boolean) -> Unit = {},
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
                    else "${prefs.themeMode.label} • ${prefs.animationIntensity.label}",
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
                top = 6.dp,
                bottom = bottomContentPadding
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Theme & Look
            item(key = "theme_section") {
                SettingsGroup(title = "Theme & Look") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val themeOptions = listOf(
                            TempoThemeMode.LIGHT to "Light",
                            TempoThemeMode.DARK to "Dark",
                            TempoThemeMode.SYSTEM to "System",
                            TempoThemeMode.LIQUID_GLASS to "Glass"
                        )
                        val selectedIdx = themeOptions.indexOfFirst { it.first == prefs.themeMode }.coerceAtLeast(0)
                        SlidingCapsuleControl(
                            options = themeOptions.map { it.second },
                            selectedIndex = selectedIdx,
                            onSelect = { idx ->
                                motion.confirm(haptics)
                                onSetThemeMode(themeOptions[idx].first)
                            },
                            activePillColor = palette.primaryContainer,
                            modifier = Modifier.testTag("settings_theme_capsule")
                        )
                        Text(
                            text = prefs.themeMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    SettingsDivider()

                    // Accent color picker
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
                                text = "Accent color",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.inkPrimary
                            )
                            Text(
                                text = prefs.accentColor.label,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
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

                    // Custom Background + 0dp-min Blur Slider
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
                                    text = "Custom background",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.inkPrimary
                                )
                                Text(
                                    text = if (prefs.customBackgroundUri != null) "Custom image active" else "Artwork colors across app",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (prefs.customBackgroundUri != null) palette.primary else palette.inkMuted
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
                                border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_pick_custom_bg_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (prefs.customBackgroundUri != null) "Change image" else "Choose image",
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
                                        .height(48.dp)
                                        .testTag("settings_clear_custom_bg_button")
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 18.dp),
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
                            Spacer(Modifier.height(14.dp))
                            SimpleCenteredSliderBlock(
                                title = "Background blur",
                                valueLabel = if (prefs.customBackgroundBlur < 0.5f) "0dp (Sharp)"
                                else "${prefs.customBackgroundBlur.roundToInt()}dp",
                                value = prefs.customBackgroundBlur.coerceIn(
                                    AppPreferences.MIN_CUSTOM_BG_BLUR,
                                    AppPreferences.MAX_CUSTOM_BG_BLUR
                                ),
                                valueRange = AppPreferences.MIN_CUSTOM_BG_BLUR..AppPreferences.MAX_CUSTOM_BG_BLUR,
                                onValueChange = onSetCustomBackgroundBlur,
                                accentColor = palette.primary,
                                testTag = "settings_custom_bg_blur_slider"
                            )
                        }
                    }
                }
            }

            // 2. Audio & Equalizer
            item(key = "audio_eq_section") {
                SettingsGroup(title = "Audio & Equalizer") {
                    SimpleValueActionRow(
                        icon = Icons.Rounded.Equalizer,
                        iconTint = if (equalizer.enabled) palette.primary else palette.inkSecondary,
                        title = "Equalizer",
                        valueLabel = if (equalizer.enabled) "${equalizer.presetName} • Active" else "Off (Flat)",
                        valueColor = if (equalizer.enabled) palette.primary else palette.inkMuted,
                        onClick = {
                            motion.tick(haptics)
                            onOpenEqualizer()
                        },
                        showChevron = true,
                        testTag = "settings_equalizer_row"
                    )
                    SettingsDivider()
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        SimpleCenteredSliderBlock(
                            title = "Visualizer beat strength",
                            valueLabel = "${"%.1f".format(visualizerStrength)}x",
                            value = visualizerStrength.coerceIn(
                                AppPreferences.MIN_VIZ_STRENGTH,
                                AppPreferences.MAX_VIZ_STRENGTH
                            ),
                            valueRange = AppPreferences.MIN_VIZ_STRENGTH..AppPreferences.MAX_VIZ_STRENGTH,
                            onValueChange = { raw ->
                                val stepped = ((raw * 10f).roundToInt() / 10f)
                                    .coerceIn(AppPreferences.MIN_VIZ_STRENGTH, AppPreferences.MAX_VIZ_STRENGTH)
                                onSetVisualizerStrength(stepped)
                            },
                            accentColor = palette.primary,
                            enabled = prefs.liveVisualizerEnabled && !prefs.performanceModeEnabled,
                            testTag = "settings_viz_strength_slider"
                        )
                    }
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Shield,
                        iconTint = palette.primary,
                        title = "Soft-knee peak limiter",
                        subtitle = "Prevents distortion on bass boost",
                        checked = prefs.peakLimiterEnabled,
                        onCheckedChange = onSetPeakLimiter
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.GraphicEq,
                        iconTint = palette.primary,
                        title = "Loudness normalization",
                        subtitle = "Consistent volume across tracks",
                        checked = prefs.loudnessNormalizationEnabled,
                        onCheckedChange = onSetLoudnessNormalization,
                        testTag = "settings_loudness_norm_switch"
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = TempoIcons.AudioModWave,
                        iconTint = palette.primary,
                        title = "Keep Audio Mod across songs",
                        subtitle = "Remember preset on restart",
                        checked = prefs.audioModStayOn,
                        onCheckedChange = onSetAudioModStayOn
                    )
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.RestartAlt,
                        iconTint = palette.inkSecondary,
                        title = "Reset Audio Mod",
                        valueLabel = "Restore flat response",
                        valueColor = palette.inkMuted,
                        onClick = onResetAudioMod
                    )
                }
            }

            // 3. Playback
            item(key = "playback_section") {
                SettingsGroup(title = "Playback") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        SimpleCenteredSliderBlock(
                            title = "Crossfade between tracks",
                            valueLabel = if (prefs.crossfadeSeconds == 0) "Off"
                            else if (prefs.crossfadeSeconds == 1) "1 second"
                            else "${prefs.crossfadeSeconds} seconds",
                            value = prefs.crossfadeSeconds.toFloat(),
                            valueRange = 0f..12f,
                            steps = 11,
                            onValueChange = { onSetCrossfadeSeconds(it.roundToInt()) },
                            accentColor = palette.primary,
                            testTag = "settings_crossfade_slider"
                        )
                    }
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = TempoIcons.CrossfadeOverlap,
                        iconTint = palette.secondary,
                        title = "Smart crossfade",
                        subtitle = "Skips fade on quiet track endings",
                        checked = prefs.smartCrossfadeEnabled,
                        onCheckedChange = onSetSmartCrossfade,
                        testTag = "settings_smart_crossfade_switch"
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.History,
                        iconTint = palette.inkSecondary,
                        title = "Resume last position",
                        subtitle = "Remember where you stopped",
                        checked = prefs.resumeLastPosition,
                        onCheckedChange = onSetResumeLastPosition
                    )
                }
            }

            // 4. Smart Intelligence & Motion
            item(key = "smart_motion_section") {
                SettingsGroup(title = "Smart Intelligence & Motion") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Refresh,
                        iconTint = palette.primary,
                        title = "True Shuffle",
                        subtitle = "Prevents back-to-back same artist",
                        checked = prefs.trueShuffleEnabled,
                        onCheckedChange = onSetTrueShuffle,
                        testTag = "settings_true_shuffle_switch"
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Bolt,
                        iconTint = palette.secondary,
                        title = "DJ Flow (Harmonic Queue)",
                        subtitle = "Matches BPM & Camelot keys",
                        checked = prefs.djFlowEnabled,
                        onCheckedChange = onSetDjFlow,
                        testTag = "settings_dj_flow_switch"
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.AutoAwesome,
                        iconTint = palette.primary,
                        title = "Context suggestions",
                        subtitle = "Hints for $audioOutputLabel & folders",
                        checked = prefs.contextAwareAudioModEnabled,
                        onCheckedChange = onSetContextAwareAudioMod,
                        testTag = "settings_context_audiomod_switch"
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Bolt,
                        iconTint = if (prefs.performanceModeEnabled) palette.secondary else palette.primary,
                        title = "Performance mode",
                        subtitle = "Disables heavy glows & spring effects",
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
                                text = "Motion intensity",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (prefs.performanceModeEnabled) palette.inkMuted else palette.inkPrimary
                            )
                            Text(
                                text = if (prefs.performanceModeEnabled) "Eco" else prefs.animationIntensity.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.primary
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
                        title = "Ambient album glow",
                        subtitle = "Soft color wash on Now Playing",
                        checked = prefs.ambientGlowEnabled && !prefs.performanceModeEnabled,
                        enabled = !prefs.performanceModeEnabled,
                        onCheckedChange = onSetAmbientGlow
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.GraphicEq,
                        iconTint = palette.primary,
                        title = "Live visualizer",
                        subtitle = "Beat-reactive halo around cover",
                        checked = prefs.liveVisualizerEnabled && !prefs.performanceModeEnabled,
                        enabled = !prefs.performanceModeEnabled,
                        onCheckedChange = onSetLiveVisualizer
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Vibration,
                        iconTint = palette.inkSecondary,
                        title = "Haptic feedback",
                        subtitle = "Tactile response on buttons & scrub",
                        checked = prefs.hapticsEnabled,
                        onCheckedChange = onSetHaptics
                    )
                }
            }

            // 5. Library & Folders
            item(key = "library_section") {
                SettingsGroup(title = "Library & Folders") {
                    SimpleValueActionRow(
                        icon = Icons.Rounded.Refresh,
                        iconTint = palette.primary,
                        title = "Rescan device music",
                        valueLabel = "$trackCount cached songs",
                        valueColor = palette.primary,
                        onClick = onRescanMusic
                    )
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.FolderOpen,
                        iconTint = palette.inkSecondary,
                        title = "Import music folder",
                        valueLabel = if (savedAudioFolders.isEmpty()) "Zero-permission folder access"
                        else "${savedAudioFolders.size} audio folder(s) linked",
                        valueColor = if (savedAudioFolders.isEmpty()) palette.inkMuted else palette.primary,
                        onClick = onImportMusicFolder,
                        testTag = "settings_add_audio_folder_row"
                    )
                    savedAudioFolders.forEach { (treeUri, label) ->
                        SettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = palette.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onRemoveAudioFolder(treeUri) },
                                modifier = Modifier.testTag("remove_audio_folder_${treeUri.hashCode()}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove audio folder $label",
                                    tint = palette.inkMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.LibraryMusic,
                        iconTint = palette.inkSecondary,
                        title = "Import audio files",
                        valueLabel = "MP3, FLAC, M4A, WAV, OGG, Opus",
                        valueColor = palette.inkMuted,
                        onClick = onImportMusicFiles
                    )
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.CreateNewFolder,
                        iconTint = palette.secondary,
                        title = "Add video folder",
                        valueLabel = if (savedVideoFolders.isEmpty()) "Select a folder with videos"
                        else "${savedVideoFolders.size} video folder(s) linked",
                        valueColor = palette.secondary,
                        onClick = onAddVideoFolder,
                        testTag = "settings_add_video_folder_row"
                    )
                    savedVideoFolders.forEach { (treeUri, label) ->
                        SettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = palette.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onRemoveVideoFolder(treeUri) },
                                modifier = Modifier.testTag("remove_video_folder_${treeUri.hashCode()}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove folder $label",
                                    tint = palette.inkMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.VideoLibrary,
                        iconTint = palette.secondary,
                        title = "Add videos from gallery",
                        valueLabel = "$videoCount cached videos",
                        valueColor = palette.inkMuted,
                        onClick = onAddVideos
                    )
                    if (scannerStatusText.isNotBlank()) {
                        SettingsDivider()
                        SimpleValueActionRow(
                            icon = Icons.Rounded.Shield,
                            iconTint = palette.inkSecondary,
                            title = "Offline index status",
                            valueLabel = scannerStatusText,
                            valueColor = palette.inkMuted,
                            onClick = onRescanMusic
                        )
                    }
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.CleaningServices,
                        iconTint = palette.inkSecondary,
                        title = "Clear fetched lyrics",
                        valueLabel = "Remove encrypted offline lyrics",
                        valueColor = palette.inkMuted,
                        onClick = onClearFetchedLyrics,
                        testTag = "settings_clear_lyrics_row"
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Image,
                        iconTint = if (prefs.youtubeCoverFallbackEnabled) palette.secondary else palette.inkSecondary,
                        title = androidx.compose.ui.res.stringResource(com.example.R.string.youtube_fallback_title),
                        subtitle = androidx.compose.ui.res.stringResource(com.example.R.string.youtube_fallback_subtitle),
                        checked = prefs.youtubeCoverFallbackEnabled,
                        accentColor = palette.secondary,
                        onCheckedChange = onSetYoutubeCoverFallback,
                        testTag = "settings_youtube_fallback_switch"
                    )
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.Image,
                        iconTint = palette.inkSecondary,
                        title = "Clear fetched covers",
                        valueLabel = "Keep embedded local artwork",
                        valueColor = palette.inkMuted,
                        onClick = onClearFetchedCovers,
                        testTag = "settings_clear_covers_row"
                    )
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.CleaningServices,
                        iconTint = palette.inkSecondary,
                        title = "Clear artwork cache",
                        valueLabel = "Using ${formatFileSize(cacheSizeBytes)}",
                        valueColor = palette.inkMuted,
                        onClick = onClearCache
                    )
                }
            }

            // 6. About
            item(key = "about_section") {
                SettingsGroup(title = "About") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Info, null, tint = palette.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tempo Studio",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.inkPrimary
                            )
                            Text(
                                text = "v1.0 • Offline Audio Mod, 5-Band EQ & VLC Video",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.primary
                            )
                        }
                    }
                    SettingsDivider()
                    SimpleValueActionRow(
                        icon = Icons.Rounded.PlayCircleOutline,
                        iconTint = palette.primary,
                        title = "Replay intro tutorial",
                        valueLabel = "Quick-start walkthrough",
                        valueColor = palette.inkMuted,
                        onClick = onReplayTutorial
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalTempoPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = palette.inkSecondary,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
        )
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
private fun SimpleCenteredSliderBlock(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    accentColor: Color,
    steps: Int = 0,
    enabled: Boolean = true,
    testTag: String? = null
) {
    val palette = LocalTempoPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) palette.inkPrimary else palette.inkMuted
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = valueLabel,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) accentColor else palette.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = palette.inkPrimary,
                activeTrackColor = accentColor,
                inactiveTrackColor = palette.surfaceHigh,
                disabledThumbColor = palette.inkMuted,
                disabledActiveTrackColor = palette.inkMuted.copy(alpha = 0.4f),
                disabledInactiveTrackColor = palette.surfaceHigh
            ),
            modifier = if (testTag != null) Modifier.fillMaxWidth().testTag(testTag) else Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SimpleValueActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    valueLabel: String,
    valueColor: Color,
    onClick: () -> Unit,
    showChevron: Boolean = false,
    testTag: String? = null
) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .let { if (testTag != null) it.testTag(testTag) else it },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.inkPrimary
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodySmall,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.inkMuted
            )
        }
    }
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
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) palette.inkPrimary else palette.inkMuted
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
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
            listOf(
                palette.primary.copy(alpha = 0.72f),
                palette.surfaceHigh,
                palette.secondary.copy(alpha = 0.68f)
            )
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
