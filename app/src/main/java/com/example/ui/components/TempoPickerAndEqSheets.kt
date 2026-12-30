package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.EqualizerParams
import com.example.data.model.EqualizerPresets
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.contrastingInk
import com.example.util.FuzzySearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Immutable
data class SelectableMediaRow(
    val key: String,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val trailingBadge: String,
    val alreadyAdded: Boolean = false
)

/**
 * Large, expandable, searchable multi-select sheet shared by:
 * - Music Queue (`Up Next` `+` button)
 * - Music Playlists (`Add Songs`)
 * - Video Playlists (`Add Videos`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchableMultiPickerSheet(
    title: String,
    subtitle: String,
    items: List<SelectableMediaRow>,
    confirmLabel: (Int) -> String,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    searchPlaceholder: String = "Search by title, artist, or folder..."
) {
    val palette = LocalTempoPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }

    val filtered by produceState(initialValue = items, items, query) {
        value = withContext(Dispatchers.Default) {
            val q = query.trim()
            if (q.isEmpty()) {
                items
            } else {
                items.mapNotNull { row ->
                    val best = maxOf(
                        FuzzySearch.score(q, row.title),
                        FuzzySearch.score(q, row.subtitle)
                    )
                    if (best > 0) row to best else null
                }
                    .sortedByDescending { it.second }
                    .map { it.first }
            }
        }
    }

    TempoModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentColor = palette.inkPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .testTag("enlarged_picker_sheet")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary)
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("picker_close_button")
                ) {
                    Icon(painterResource(R.drawable.ic_ui_close), contentDescription = "Close", tint = palette.inkSecondary)
                }
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(searchPlaceholder, color = palette.inkMuted) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_search), contentDescription = null, tint = palette.primary) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(painterResource(R.drawable.ic_ui_close), contentDescription = "Clear search", tint = palette.inkMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primary,
                    unfocusedBorderColor = palette.border,
                    focusedTextColor = palette.inkPrimary,
                    unfocusedTextColor = palette.inkPrimary,
                    focusedContainerColor = palette.surfaceRaised.copy(alpha = 0.7f),
                    unfocusedContainerColor = palette.surfaceRaised.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("picker_search_input")
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${filtered.size} available • ${selectedKeys.size} selected",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val selectable = filtered.filterNot { it.alreadyAdded }.map { it.key }.toSet()
                        selectedKeys = selectedKeys + selectable
                    }) {
                        Text("Select All", color = palette.primary)
                    }
                    if (selectedKeys.isNotEmpty()) {
                        TextButton(onClick = { selectedKeys = emptySet() }) {
                            Text("Clear", color = palette.inkMuted)
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(filtered, key = { it.key }) { item ->
                    val isChecked = item.key in selectedKeys
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isChecked) palette.primary.copy(alpha = 0.14f) else palette.surfaceRaised.copy(alpha = 0.65f),
                        border = BorderStroke(
                            1.dp,
                            if (isChecked) palette.primary.copy(alpha = 0.6f) else palette.borderSubtle
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !item.alreadyAdded) {
                                selectedKeys = if (isChecked) selectedKeys - item.key else selectedKeys + item.key
                            }
                            .testTag("picker_row_${item.key.hashCode()}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TempoArtwork(
                                artUri = item.artworkUri,
                                contentDescription = item.title,
                                cornerRadius = 10.dp,
                                modifier = Modifier.size(46.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (item.alreadyAdded) palette.inkMuted else palette.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.trailingBadge,
                                style = MonoTimeStyle,
                                color = palette.inkMuted
                            )
                            Spacer(Modifier.width(4.dp))
                            if (item.alreadyAdded) {
                                Icon(
                                    painterResource(R.drawable.ic_ui_check),
                                    contentDescription = "Already added",
                                    tint = palette.inkMuted,
                                    modifier = Modifier.padding(horizontal = 10.dp).size(20.dp)
                                )
                            } else {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selectedKeys = if (checked) selectedKeys + item.key else selectedKeys - item.key
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = palette.primary,
                                        checkmarkColor = palette.onPrimary,
                                        uncheckedColor = palette.inkMuted
                                    )
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Button(
                onClick = { onConfirm(selectedKeys.toList()) },
                enabled = selectedKeys.isNotEmpty(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("picker_confirm_button")
            ) {
                Text(
                    text = confirmLabel(selectedKeys.size),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

/**
 * Functioning 5-band real-time Equalizer studio sheet accessible from Now Playing and Settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    equalizer: EqualizerParams,
    accentOverride: Color? = null,
    onUpdateEqualizer: (EqualizerParams) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalTempoPalette.current
    val rawAccent = accentOverride ?: palette.primary
    val accent = CoverPalette.ensureContrast(rawAccent, palette.sheetSurface, 4.5)
    val accentIcon = CoverPalette.ensureContrast(rawAccent, palette.sheetSurface, 3.0)
    val accentContainer = accentIcon.copy(alpha = if (palette.isLight) 0.14f else 0.20f)
    val accentOnContainer = CoverPalette.ensureContrast(
        accent,
        CoverPalette.compositeOver(accentContainer, palette.sheetSurface),
        4.5
    )
    val onAccent = contrastingInk(accentIcon)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TempoModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentColor = palette.inkPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("equalizer_sheet")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accentContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(if (equalizer.enabled) R.drawable.ic_ui_equalizer_filled else R.drawable.ic_ui_equalizer),
                        contentDescription = null,
                        tint = accentIcon
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Equalizer", style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
                    Text(
                        text = if (equalizer.enabled) "${equalizer.presetName} • Active" else "Bypassed (Flat)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (equalizer.enabled) accent else palette.inkMuted
                    )
                }
                IconButton(
                    onClick = {
                        onUpdateEqualizer(EqualizerParams(enabled = true, presetName = "Flat", bandsDb = EqualizerParams.DEFAULT_BANDS))
                    },
                    modifier = Modifier.testTag("eq_reset_button")
                ) {
                    Icon(painterResource(R.drawable.ic_ui_refresh), contentDescription = "Reset flat", tint = palette.inkSecondary)
                }
                Switch(
                    checked = equalizer.enabled,
                    onCheckedChange = { enabled ->
                        onUpdateEqualizer(equalizer.copy(enabled = enabled))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = onAccent,
                        checkedTrackColor = accentIcon
                    ),
                    modifier = Modifier.testTag("eq_master_switch")
                )
            }

            Spacer(Modifier.height(14.dp))

            // Smooth spline curve preview showing current 5-band frequency response
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceRaised.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, palette.cardBorderBrush(if (equalizer.enabled) accent else null)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    val midY = size.height / 2f
                    // Zero dB baseline
                    drawLine(
                        color = palette.inkMuted.copy(alpha = 0.25f),
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 1.dp.toPx()
                    )
                    val points = equalizer.bandsDb.mapIndexed { idx, db ->
                        val x = (idx / 4f) * size.width
                        val normalized = if (equalizer.enabled) (db / 12f).coerceIn(-1f, 1f) else 0f
                        val y = midY - normalized * (size.height * 0.42f)
                        Offset(x, y)
                    }
                    if (points.isNotEmpty()) {
                        val curvePath = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 0 until points.lastIndex) {
                                val p0 = points[i]
                                val p1 = points[i + 1]
                                val cx = (p0.x + p1.x) / 2f
                                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                            }
                        }
                        drawPath(
                            path = curvePath,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    if (equalizer.enabled) accent else palette.inkMuted,
                                    if (equalizer.enabled) palette.secondary else palette.inkMuted
                                )
                            ),
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                        points.forEach { pt ->
                            drawCircle(
                                color = if (equalizer.enabled) accent else palette.inkMuted,
                                radius = 4.5.dp.toPx(),
                                center = pt
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Preset chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(EqualizerPresets.all, key = { it.name }) { preset ->
                    val selected = equalizer.presetName == preset.name
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onUpdateEqualizer(
                                EqualizerParams(
                                    enabled = true,
                                    presetName = preset.name,
                                    bandsDb = preset.bandsDb
                                )
                            )
                        },
                        label = { Text(preset.name) },
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = palette.borderSubtle,
                            selectedBorderColor = accentIcon,
                            borderWidth = 1.dp,
                            selectedBorderWidth = 1.5.dp
                        ),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentContainer,
                            selectedLabelColor = accentOnContainer
                        )
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 5-band frequency sliders
            EqualizerParams.BAND_LABELS.forEachIndexed { idx, label ->
                val db = equalizer.bandsDb.getOrElse(idx) { 0f }
                val sign = if (db > 0.05f) "+" else ""
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MonoTimeStyle,
                        color = palette.inkSecondary,
                        modifier = Modifier.width(58.dp)
                    )
                    Slider(
                        value = db,
                        onValueChange = { newVal ->
                            val updated = equalizer.bandsDb.toMutableList()
                            while (updated.size < 5) updated.add(0f)
                            updated[idx] = (newVal * 2f).roundToInt() / 2f
                            onUpdateEqualizer(
                                EqualizerParams(
                                    enabled = true,
                                    presetName = "Custom",
                                    bandsDb = updated
                                )
                            )
                        },
                        valueRange = -12f..12f,
                        colors = SliderDefaults.colors(
                            thumbColor = accentIcon,
                            activeTrackColor = accentIcon,
                            inactiveTrackColor = palette.inkMuted.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("eq_band_slider_$idx")
                    )
                    Text(
                        text = "$sign${"%.1f".format(db)} dB",
                        style = MonoTimeStyle,
                        color = if (equalizer.enabled && kotlin.math.abs(db) > 0.1f) accent else palette.inkMuted,
                        modifier = Modifier.width(64.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
