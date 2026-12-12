package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.EqualizerState
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.SettingsIssue
import kotlin.math.roundToInt

@Composable
internal fun StudioEqualizer(
    state: ProbeState,
    openingSony: Boolean,
    onLoad: () -> Unit,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit
) {
    val ready = state.status == ControlStatus.READY
    val enabled = ready && !openingSony && !state.pending && !state.settingsPending
    val confirmed = state.equalizer.takeIf { ready }
    var requested by remember(ready, state.selection.target) { mutableStateOf(false) }
    var presetsExpanded by rememberSaveable { mutableStateOf(false) }
    var editExpanded by rememberSaveable { mutableStateOf(false) }
    var copyTarget by remember(state.selection.target, confirmed?.preset) {
        mutableStateOf<Int?>(null)
    }
    var recent by rememberSaveable(state.selection.target?.address) {
        mutableStateOf(arrayListOf<Int>())
    }
    LaunchedEffect(enabled, ready, requested, confirmed) {
        if (enabled && !requested) {
            requested = true
            if (confirmed == null) onLoad()
        }
    }
    LaunchedEffect(confirmed?.preset) {
        confirmed?.preset?.let { preset ->
            recent = ArrayList((listOf(preset) + recent).distinct().take(6))
        }
    }
    val available = confirmed?.supportedPresets.orEmpty().distinct()
    val quick = quickEqualizerPresets(available, confirmed?.preset, recent)
    val writable = available.filter { it in 0xa0..0xa4 }
    val target = confirmed?.preset?.takeIf(writable::contains) ?: copyTarget
    val frequencies = confirmed?.frequencies.orEmpty()
    val maxLevel = confirmed?.maxLevel ?: 0
    val starting = confirmed?.bands?.takeIf {
        it.size == frequencies.size && frequencies.size > 1 &&
            maxLevel > 0
    }
    val reference = starting ?: List(frequencies.size) { maxLevel / 2 }
    var preview by remember(confirmed, target) { mutableStateOf(reference) }
    LaunchedEffect(enabled, state.settingsIssue) {
        if (enabled) preview = reference
    }
    val changePreset: (Int) -> Unit = { preset ->
        if (enabled && preset in available && preset != confirmed?.preset) {
            editExpanded = false
            copyTarget = null
            onApplyPreset(preset)
        }
    }
    StudioCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioHeading(R.string.studio_eq_title, Modifier.weight(1f))
            StudioBusyIndicator(
                state.settingsPending,
                stringResource(R.string.status_switching)
            )
        }
        val value = when {
            confirmed != null -> stringResource(
                R.string.eq_settings_current_preset,
                presetName(confirmed.preset)
            )

            !ready -> stringResource(R.string.studio_status_no_connection)

            state.settingsIssue != null -> stringResource(R.string.studio_status_no_data)

            else -> stringResource(R.string.studio_status_reading)
        }
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            repeat(3) { index ->
                val preset = quick.getOrNull(index)
                StudioPresetButton(
                    preset?.let { presetName(it) } ?: "—",
                    preset != null && confirmed?.preset == preset,
                    enabled && preset != null,
                    Modifier.weight(1f)
                ) { if (preset != null) changePreset(preset) }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(64.dp)
                .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            if (confirmed != null && (starting != null || (editExpanded && target != null))) {
                EqualizerPlot(
                    confirmed,
                    if (editExpanded &&
                        target != null
                    ) {
                        preview
                    } else {
                        starting.orEmpty()
                    },
                    62.dp
                )
            } else {
                Text(
                    stringResource(R.string.studio_eq_curve_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        StudioDisclosure(
            R.string.studio_eq_all_presets,
            presetsExpanded,
            enabled = enabled && available.isNotEmpty(),
            onClick = { presetsExpanded = !presetsExpanded }
        )
        if (presetsExpanded && confirmed != null) {
            Column(Modifier.selectableGroup()) {
                for (preset in available) {
                    ChoiceRow(presetName(preset), preset == confirmed.preset, enabled) {
                        changePreset(preset)
                    }
                }
            }
        }
        StudioDisclosure(
            R.string.studio_eq_edit_bands,
            editExpanded,
            enabled = enabled && writable.isNotEmpty() && frequencies.size > 1 && maxLevel > 0,
            onClick = {
                editExpanded = !editExpanded
                if (!editExpanded) copyTarget = null
            }
        )
        if (editExpanded && confirmed != null && frequencies.size > 1 && maxLevel > 0) {
            if (target == null && writable.isNotEmpty()) {
                Text(stringResource(R.string.studio_eq_choose_copy_slot))
                Column(Modifier.selectableGroup()) {
                    for (preset in writable) {
                        ChoiceRow(presetName(preset), false, enabled) { copyTarget = preset }
                    }
                }
            } else if (target != null) {
                Text(
                    stringResource(R.string.studio_eq_auto_target, presetName(target)),
                    style = MaterialTheme.typography.bodySmall
                )
                if (starting == null) {
                    Text(
                        stringResource(R.string.studio_eq_flat_preview),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val center = maxLevel / 2
                frequencies.forEachIndexed { index, hz ->
                    EqualizerBand(
                        frequency = hz,
                        signedLevel = preview[index] - center,
                        min = -center,
                        max = maxLevel - center,
                        enabled = enabled,
                        onChange = { level ->
                            preview = preview.toMutableList().apply { set(index, level + center) }
                        },
                        onFinished = {
                            if (enabled && preview != reference) onApplyBands(target, preview)
                        }
                    )
                }
            }
        }
        if (ready && state.settingsIssue != null) {
            TextButton(onClick = onLoad, enabled = enabled) {
                Text(stringResource(R.string.headphone_settings_refresh))
            }
        }
    }
}

internal fun quickEqualizerPresets(
    available: List<Int>,
    selected: Int?,
    recent: List<Int>
): List<Int> = (listOfNotNull(0x00, selected) + recent + available)
    .filter(available::contains)
    .distinct()
    .take(3)

@Composable
private fun StudioPresetButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    Surface(
        modifier = modifier,
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = when {
            selected -> colors.onPrimaryContainer
            enabled -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
        border = BorderStroke(
            1.dp,
            if (selected) colors.primaryContainer else colors.outlineVariant
        )
    ) {
        Box(
            Modifier.selectable(
                selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick
            )
                .heightIn(min = 48.dp).padding(horizontal = 5.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal fun SettingsIssue.feedbackLabel(): Int = when (this) {
    SettingsIssue.UNAVAILABLE -> R.string.headphone_settings_unavailable
    SettingsIssue.REJECTED -> R.string.headphone_settings_rejected
    SettingsIssue.FAILED -> R.string.headphone_settings_failed
    SettingsIssue.LINK_UNVERIFIED -> R.string.link_unverified
    SettingsIssue.PEER_UNVERIFIED -> R.string.peer_connect_unverified
    SettingsIssue.POWER_UNVERIFIED -> R.string.power_unverified
}

@Composable
internal fun AmbientLevelRow(
    confirmed: AmbientSettings?,
    enabled: Boolean,
    settingsIssue: SettingsIssue?,
    onApply: (AmbientSettings, AmbientSettings) -> Unit
) {
    var level by remember(confirmed) { mutableStateOf(confirmed?.level ?: 1) }
    // A refusal may leave confirmed settings unchanged; restore that actual reading.
    LaunchedEffect(enabled, settingsIssue) {
        if (enabled) level = confirmed?.level ?: 1
    }
    val label = stringResource(R.string.ambient_settings_level)
    val readout = when {
        confirmed == null -> "—"
        confirmed.automatic -> stringResource(R.string.dsee_auto)
        else -> stringResource(R.string.studio_level_readout, level)
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f))
        Text(
            readout,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
        )
    }
    StudioLevelSlider(
        level = level,
        label = label,
        enabled = enabled && confirmed?.automatic == false,
        onChange = { level = it },
        onFinished = {
            if (enabled && confirmed != null && !confirmed.automatic && level != confirmed.level) {
                onApply(confirmed, confirmed.copy(level = level))
            }
        },
        displayedValue = readout
    )
}

@Composable
internal fun AmbientControls(
    confirmed: AmbientSettings,
    enabled: Boolean,
    onApply: (AmbientSettings, AmbientSettings) -> Unit,
    settingsIssue: SettingsIssue?,
    showLevel: Boolean = true
) {
    if (showLevel &&
        !confirmed.automatic
    ) {
        AmbientLevelRow(confirmed, enabled, settingsIssue, onApply)
    }
    SettingSwitch(
        title = stringResource(R.string.ambient_settings_focus_voice),
        checked = confirmed.voiceFocus,
        enabled = enabled,
        onChange = { onApply(confirmed, confirmed.copy(voiceFocus = it)) }
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    SettingSwitch(
        title = stringResource(R.string.ambient_settings_automatic),
        checked = confirmed.automatic,
        enabled = enabled,
        onChange = { onApply(confirmed, confirmed.copy(automatic = it)) }
    )
    if (confirmed.automatic) {
        Text(stringResource(R.string.ambient_settings_sensitivity))
        Column(Modifier.selectableGroup()) {
            AmbientSensitivity.entries.forEach { sensitivity ->
                ChoiceRow(
                    text = stringResource(sensitivity.label()),
                    selected = confirmed.sensitivity == sensitivity,
                    enabled = enabled,
                    onClick = {
                        if (confirmed.sensitivity != sensitivity) {
                            onApply(confirmed, confirmed.copy(sensitivity = sensitivity))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun EqualizerBand(
    frequency: Int,
    signedLevel: Int,
    min: Int,
    max: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    onFinished: () -> Unit
) {
    val label = stringResource(R.string.eq_settings_frequency, frequency)
    val value = stringResource(R.string.eq_settings_gain, signedLevel)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.widthIn(min = 70.dp))
        Slider(
            value = signedLevel.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            onValueChangeFinished = onFinished,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = label
                stateDescription = value
            },
            enabled = enabled,
            valueRange = min.toFloat()..max.toFloat(),
            steps = (max - min - 1).coerceAtLeast(0)
        )
        Text(value, Modifier.widthIn(min = 28.dp))
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = title },
            enabled = enabled
        )
    }
}

@Composable
private fun ChoiceRow(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(
            selected = selected,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = onClick
        ).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RadioButton(selected = selected, enabled = enabled, onClick = null)
        Text(text)
    }
}

private fun AmbientSensitivity.label(): Int = when (this) {
    AmbientSensitivity.STANDARD -> R.string.ambient_settings_sensitivity_standard
    AmbientSensitivity.HIGH -> R.string.ambient_settings_sensitivity_high
    AmbientSensitivity.LOW -> R.string.ambient_settings_sensitivity_low
}

@Composable
private fun presetName(preset: Int): String = when (preset) {
    0x00 -> stringResource(R.string.mode_off)
    0x20 -> stringResource(R.string.eq_preset_vocal)
    0x30 -> stringResource(R.string.eq_preset_bass_boost)
    0x31 -> stringResource(R.string.eq_preset_treble_boost)
    0x32 -> stringResource(R.string.eq_preset_excited)
    0x33 -> stringResource(R.string.eq_preset_mellow)
    in 0xa0..0xa4 -> stringResource(R.string.eq_preset_custom, preset - 0xa0 + 1)
    else -> stringResource(R.string.eq_preset_other, preset)
}
