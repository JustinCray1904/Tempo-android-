package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.unit.dp
import com.example.data.model.AudioModParams
import com.example.data.model.AudioModPreset
import com.example.data.model.BuiltInPresets
import com.example.ui.AudioModUiState
import com.example.ui.components.SlidingCapsuleControl
import com.example.ui.components.TempoVisualizerRibbon
import com.example.ui.icons.TempoIcons
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle
import kotlin.math.roundToInt

/**
 * Compact, uncluttered Audio Mod bottom sheet (Tape Mode only):
 * - Opaque/deep-frosted backing ([palette.sheetSurface]) so underlying text never bleeds through.
 * - Height-capped cleanly to keep the sheet feeling like a sleek studio drawer, never full-screen.
 * - 3 tidy tabs inside: Presets | Tune | Saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioModSheet(
    state: AudioModUiState,
    customMods: List<AudioModPreset>,
    stayOn: Boolean,
    audioEnergyFlow: StateFlow<Float>,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onSetStayOn: (Boolean) -> Unit,
    onApplyPreset: (AudioModPreset) -> Unit,
    onUpdateParams: ((AudioModParams) -> AudioModParams) -> Unit,
    onSaveCustomMod: (String) -> Unit,
    onDeleteCustomMod: (AudioModPreset) -> Unit,
    onImportTempMod: () -> Unit,
    onExportTempMod: (AudioModPreset?) -> Unit,
    onReset: () -> Unit
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val params = state.params
    val accent = palette.primary
    var saveDialogOpen by remember { mutableStateOf(false) }
    var overwriteConfirmName by remember { mutableStateOf<String?>(null) }
    var selectedSection by remember { mutableIntStateOf(0) } // 0=Presets, 1=Tune, 2=Saved
    val audioEnergy by audioEnergyFlow.collectAsStateWithLifecycle()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.sheetSurface,
        scrimColor = Color.Black.copy(alpha = 0.56f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp)
        ) {
            // Compact Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (params.enabled) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.55f))
                        .border(1.dp, palette.cardBorderBrush(if (params.enabled) accent else null), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TempoIcons.AudioModWave,
                        contentDescription = null,
                        tint = if (params.enabled) accent else palette.inkSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Audio Mod",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.inkPrimary
                    )
                    Text(
                        text = if (state.isDirtyUnsaved) "Unsaved • session only" else state.activePresetName,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.isDirtyUnsaved) palette.secondary else palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = params.enabled,
                    onCheckedChange = {
                        motion.confirm(haptics)
                        onSetEnabled(it)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.onPrimary,
                        checkedTrackColor = accent,
                        uncheckedTrackColor = palette.surfaceHigh,
                        uncheckedBorderColor = palette.border
                    ),
                    modifier = Modifier.testTag("audiomod_master_switch")
                )
            }

            Spacer(Modifier.height(10.dp))

            // Sleek compact visualizer ribbon
            TempoVisualizerRibbon(
                params = params,
                audioEnergy = audioEnergy,
                isPlaying = isPlaying,
                accentColor = accent,
                ribbonHeight = 46.dp
            )

            Spacer(Modifier.height(10.dp))

            // Clean 3-tab switcher: Presets | Tune | Saved
            SlidingCapsuleControl(
                options = listOf(
                    "Presets",
                    "Tune",
                    if (customMods.isEmpty()) "Saved" else "Saved (${customMods.size})"
                ),
                selectedIndex = selectedSection,
                onSelect = { selectedSection = it },
                accentColor = accent,
                containerColor = palette.background.copy(alpha = if (palette.isLiquidGlass) 0.55f else 0.72f),
                activePillColor = palette.surfaceHigh,
                testTagPrefix = "audiomod_tab"
            )

            Spacer(Modifier.height(10.dp))

            // Height-capped scrollable body so the sheet stays compact & airy
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(276.dp)
            ) {
                AnimatedContent(
                    targetState = selectedSection,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "audiomod_section"
                ) { tab ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 276.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (tab) {
                            0 -> BuiltInPresetsGrid(
                                activePresetId = state.activePresetId,
                                onApplyPreset = {
                                    motion.tick(haptics)
                                    onApplyPreset(it)
                                }
                            )

                            1 -> CompactTuneSliders(
                                params = params,
                                accent = accent,
                                onUpdateParams = onUpdateParams
                            )

                            else -> SavedModsSection(
                                customMods = customMods,
                                activePresetId = state.activePresetId,
                                stayOn = stayOn,
                                onSetStayOn = onSetStayOn,
                                onApplyPreset = {
                                    motion.tick(haptics)
                                    onApplyPreset(it)
                                },
                                onDeleteCustomMod = onDeleteCustomMod,
                                onOpenSave = { saveDialogOpen = true },
                                onImportTempMod = onImportTempMod
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }

            HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(vertical = 8.dp))

            // Compact bottom action bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { saveDialogOpen = true },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_custom_mod_button")
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Mod", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onImportTempMod,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Rounded.FileUpload, "Import .tempmod", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import", maxLines = 1)
                }
                IconButton(
                    onClick = {
                        val activeCustom = customMods.firstOrNull { it.id == state.activePresetId }
                        onExportTempMod(activeCustom)
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.FileDownload, "Export .tempmod", tint = palette.inkSecondary)
                }
                IconButton(
                    onClick = onReset,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, "Reset Audio Mod", tint = palette.inkSecondary)
                }
            }
        }
    }

    if (saveDialogOpen) {
        var modName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saveDialogOpen = false },
            containerColor = palette.sheetSurface,
            title = { Text("Save Custom Mod (.tempmod)", color = palette.inkPrimary) },
            text = {
                OutlinedTextField(
                    value = modName,
                    onValueChange = { modName = it },
                    placeholder = { Text("e.g. Midnight Velvet", color = palette.inkMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = modName.trim()
                        if (trimmed.isNotEmpty()) {
                            val collision = customMods.any { it.name.equals(trimmed, ignoreCase = true) }
                            if (collision) {
                                overwriteConfirmName = trimmed
                            } else {
                                onSaveCustomMod(trimmed)
                            }
                            saveDialogOpen = false
                        }
                    }
                ) { Text("Save", color = palette.primary) }
            },
            dismissButton = {
                TextButton(onClick = { saveDialogOpen = false }) { Text("Cancel", color = palette.inkSecondary) }
            }
        )
    }

    overwriteConfirmName?.let { existingName ->
        AlertDialog(
            onDismissRequest = { overwriteConfirmName = null },
            containerColor = palette.sheetSurface,
            title = { Text("Overwrite Preset?", color = palette.inkPrimary) },
            text = {
                Text(
                    "A custom mod named \"$existingName\" already exists. Replace it with your current settings?",
                    color = palette.inkSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCustomMod(existingName)
                        overwriteConfirmName = null
                    }
                ) { Text("Overwrite", color = palette.error) }
            },
            dismissButton = {
                TextButton(onClick = { overwriteConfirmName = null }) {
                    Text("Cancel", color = palette.inkSecondary)
                }
            }
        )
    }
}

@Composable
private fun BuiltInPresetsGrid(
    activePresetId: String?,
    onApplyPreset: (AudioModPreset) -> Unit
) {
    val palette = LocalTempoPalette.current
    val rows = remember { BuiltInPresets.all.chunked(2) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { preset ->
                    val selected = activePresetId == preset.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.28f),
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            brush = palette.cardBorderBrush(if (selected) palette.primary else null)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .tempoPressScale(targetScale = 0.96f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onApplyPreset(preset) }
                            .testTag("preset_${preset.id}")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) palette.primary else palette.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = preset.subtitle,
                                style = MonoBadgeStyle,
                                color = if (selected) palette.inkPrimary.copy(alpha = 0.85f) else palette.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CompactTuneSliders(
    params: AudioModParams,
    accent: Color,
    onUpdateParams: ((AudioModParams) -> AudioModParams) -> Unit
) {
    val palette = LocalTempoPalette.current
    val effSt = params.effectivePitchSemitones
    val sign = if (effSt > 0.05f) "+" else ""

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Tape Mode links speed & pitch for clean resampling with zero mud.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkMuted,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        SlimSliderRow(
            label = "Speed",
            valueText = "${params.speedPercent}%",
            value = params.speedPercent.toFloat(),
            valueRange = 50f..200f,
            accent = accent,
            onValueChange = { onUpdateParams { p -> p.withTapeSpeed(it.roundToInt()) } }
        )
        HorizontalDivider(color = palette.borderSubtle)
        SlimSliderRow(
            label = "Pitch (linked)",
            valueText = "$sign${"%.1f".format(effSt)} st",
            value = effSt,
            valueRange = -12f..12f,
            accent = accent,
            onValueChange = { onUpdateParams { p -> p.withTapePitch(it) } }
        )
        HorizontalDivider(color = palette.borderSubtle)
        SlimSliderRow(
            label = "Reverb",
            valueText = "${params.reverbAmount}%",
            value = params.reverbAmount.toFloat(),
            valueRange = 0f..100f,
            accent = accent,
            onValueChange = { onUpdateParams { p -> p.copy(enabled = true, tapeMode = true, reverbAmount = it.roundToInt()) } }
        )
        HorizontalDivider(color = palette.borderSubtle)
        SlimSliderRow(
            label = "Echo",
            valueText = "${params.echoAmount}%",
            value = params.echoAmount.toFloat(),
            valueRange = 0f..100f,
            accent = accent,
            onValueChange = { onUpdateParams { p -> p.copy(enabled = true, tapeMode = true, echoAmount = it.roundToInt()) } }
        )
        HorizontalDivider(color = palette.borderSubtle)
        SlimSliderRow(
            label = "Bass Boost",
            valueText = "${params.bassBoostAmount}%",
            value = params.bassBoostAmount.toFloat(),
            valueRange = 0f..100f,
            accent = accent,
            onValueChange = { onUpdateParams { p -> p.copy(enabled = true, tapeMode = true, bassBoostAmount = it.roundToInt()) } }
        )
        HorizontalDivider(color = palette.borderSubtle)
        SlimSliderRow(
            label = "Warmth / LPF",
            valueText = if (params.lowPassHz == 0) "Off" else "${params.lowPassHz} Hz",
            value = if (params.lowPassHz == 0) 12000f else params.lowPassHz.toFloat(),
            valueRange = 400f..12000f,
            accent = accent,
            onValueChange = { raw ->
                val v = raw.roundToInt()
                onUpdateParams { p -> p.copy(enabled = true, tapeMode = true, lowPassHz = if (v >= 11700) 0 else v) }
            }
        )
        HorizontalDivider(color = palette.borderSubtle)
        SlimSliderRow(
            label = "Lo-fi Saturation",
            valueText = "${params.saturationAmount}%",
            value = params.saturationAmount.toFloat(),
            valueRange = 0f..100f,
            accent = accent,
            onValueChange = { onUpdateParams { p -> p.copy(enabled = true, tapeMode = true, saturationAmount = it.roundToInt()) } }
        )
    }
}

@Composable
private fun SlimSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    val palette = LocalTempoPalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = palette.inkPrimary)
            Text(valueText, style = MonoBadgeStyle, color = accent)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = palette.inkPrimary,
                activeTrackColor = accent,
                inactiveTrackColor = palette.surfaceHigh
            ),
            modifier = Modifier.fillMaxWidth().height(34.dp)
        )
    }
}

@Composable
private fun SavedModsSection(
    customMods: List<AudioModPreset>,
    activePresetId: String?,
    stayOn: Boolean,
    onSetStayOn: (Boolean) -> Unit,
    onApplyPreset: (AudioModPreset) -> Unit,
    onDeleteCustomMod: (AudioModPreset) -> Unit,
    onOpenSave: () -> Unit,
    onImportTempMod: () -> Unit
) {
    val palette = LocalTempoPalette.current

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceHigh.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, palette.cardBorderBrush()),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Stay on across tracks", style = MaterialTheme.typography.titleSmall, color = palette.inkPrimary)
                Text(
                    "Saved mods persist on restart; unsaved tweaks reset.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted
                )
            }
            Switch(
                checked = stayOn,
                onCheckedChange = onSetStayOn,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.onPrimary,
                    checkedTrackColor = palette.primary,
                    uncheckedTrackColor = palette.surfaceHigh,
                    uncheckedBorderColor = palette.border
                )
            )
        }
    }

    if (customMods.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "No custom .tempmod presets yet",
                style = MaterialTheme.typography.titleSmall,
                color = palette.inkPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Dial in a sound in Tune and tap Save Mod, or import a .tempmod file.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkMuted
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onOpenSave) { Text("Save current", color = palette.primary) }
                TextButton(onClick = onImportTempMod) { Text("Import file", color = palette.secondary) }
            }
        }
    } else {
        customMods.forEach { preset ->
            val selected = activePresetId == preset.id
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) palette.secondaryContainer else palette.surfaceHigh.copy(alpha = 0.25f),
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    brush = palette.cardBorderBrush(if (selected) palette.secondary else null)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onApplyPreset(preset) }
                    .testTag("preset_${preset.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            preset.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) palette.secondary else palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            preset.subtitle,
                            style = MonoBadgeStyle,
                            color = palette.inkMuted
                        )
                    }
                    IconButton(onClick = { onDeleteCustomMod(preset) }) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${preset.name}",
                            tint = palette.error.copy(alpha = 0.9f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
