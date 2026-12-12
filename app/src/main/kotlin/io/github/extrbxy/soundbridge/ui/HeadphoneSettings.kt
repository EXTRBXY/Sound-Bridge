package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
internal fun EqualizerSettings(
    state: ProbeState,
    onLoad: () -> Unit,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit
) {
    val ready = state.status == ControlStatus.READY
    val enabled = ready && !state.pending && !state.settingsPending
    var initialReadRequested by remember(ready, state.selection.target) { mutableStateOf(false) }
    LaunchedEffect(enabled, initialReadRequested) {
        if (enabled && !initialReadRequested) {
            initialReadRequested = true
            if (state.equalizer == null) onLoad()
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.studio_eq_title),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.headlineMedium
        )
        StudioBusyIndicator(
            busy = state.settingsPending,
            description = stringResource(R.string.status_switching)
        )
    }

    if (!ready) {
        Text(stringResource(R.string.headphone_settings_connect))
        return
    }

    SettingsFeedback(state)
    EqualizerCard(state.equalizer, enabled, state.settingsIssue, onApplyPreset, onApplyBands)
    TextButton(onClick = onLoad, enabled = enabled) {
        Text(stringResource(R.string.headphone_settings_refresh))
    }
}

@Composable
internal fun SettingsFeedback(state: ProbeState) {
    val issue = when (state.settingsIssue) {
        SettingsIssue.UNAVAILABLE -> R.string.headphone_settings_unavailable
        SettingsIssue.REJECTED -> R.string.headphone_settings_rejected
        SettingsIssue.FAILED -> R.string.headphone_settings_failed
        SettingsIssue.LINK_UNVERIFIED -> R.string.link_unverified
        SettingsIssue.PEER_UNVERIFIED -> R.string.peer_connect_unverified
        SettingsIssue.POWER_UNVERIFIED -> R.string.power_unverified
        null -> return
    }
    Text(
        stringResource(issue),
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
internal fun EqualizerOverview(state: ProbeState, onOpen: () -> Unit) {
    val confirmed = state.equalizer.takeIf { state.status == ControlStatus.READY }
    StudioCard {
        Text(stringResource(R.string.studio_eq_title), style = MaterialTheme.typography.titleLarge)
        if (confirmed != null) {
            Text(
                stringResource(R.string.eq_settings_current_preset, presetName(confirmed.preset)),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            EqualizerPlot(confirmed, confirmed.bands)
        }
        TextButton(onClick = onOpen, enabled = state.status == ControlStatus.READY) {
            Text(stringResource(R.string.studio_eq_open))
        }
    }
}

@Composable
internal fun AmbientControls(
    confirmed: AmbientSettings,
    enabled: Boolean,
    onApply: (AmbientSettings, AmbientSettings) -> Unit,
    settingsIssue: SettingsIssue?
) {
    var level by remember(confirmed) { mutableStateOf(confirmed.level) }
    // A refusal may leave the confirmed settings unchanged; restore the real reading on completion.
    LaunchedEffect(enabled, settingsIssue) {
        if (enabled) level = confirmed.level
    }
    if (!confirmed.automatic) {
        val label = stringResource(R.string.ambient_settings_level)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, Modifier.weight(1f))
            Text(
                stringResource(R.string.studio_level_readout, level),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
            )
        }
        StudioLevelSlider(
            level = level,
            label = label,
            enabled = enabled,
            onChange = { level = it },
            onFinished = {
                if (enabled && level != confirmed.level) {
                    onApply(confirmed, confirmed.copy(level = level))
                }
            }
        )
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
private fun EqualizerCard(
    confirmed: EqualizerState?,
    enabled: Boolean,
    settingsIssue: SettingsIssue?,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit
) {
    StudioCard {
        if (confirmed == null) {
            Text(stringResource(R.string.headphone_settings_not_read))
            return@StudioCard
        }

        val editablePresets = confirmed.supportedPresets.filter { it in 0xa0..0xa4 }.distinct()
        val capabilitiesKnown = confirmed.frequencies.isNotEmpty() && confirmed.maxLevel > 0
        val confirmedBands = confirmed.bands.takeIf {
            capabilitiesKnown && it.size == confirmed.frequencies.size
        }
        val center = confirmed.maxLevel / 2
        val startingBands = confirmedBands ?: List(confirmed.frequencies.size) { center }
        val currentCustom = confirmed.preset.takeIf(editablePresets::contains)
        var chosenCopyTarget by remember(confirmed.preset, editablePresets) {
            mutableStateOf<Int?>(null)
        }
        val target = currentCustom ?: chosenCopyTarget
        var choosing by remember { mutableStateOf(false) }
        var choosingTarget by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf(false) }
        var preview by remember(confirmed, target) { mutableStateOf(startingBands) }
        LaunchedEffect(enabled, settingsIssue) {
            if (enabled) preview = startingBands
        }

        Text(
            stringResource(R.string.eq_settings_current_preset, presetName(confirmed.preset)),
            style = MaterialTheme.typography.titleMedium
        )
        TextButton(
            onClick = { choosing = true },
            enabled = enabled && confirmed.supportedPresets.isNotEmpty()
        ) {
            Text(stringResource(R.string.eq_settings_choose_preset))
        }
        if (choosing) {
            PresetPicker(
                title = R.string.eq_settings_choose_preset,
                presets = confirmed.supportedPresets,
                selectedPreset = confirmed.preset,
                enabled = enabled,
                onDismiss = { choosing = false },
                onSelect = { preset ->
                    choosing = false
                    if (preset != confirmed.preset) {
                        editing = false
                        chosenCopyTarget = null
                        onApplyPreset(preset)
                    }
                }
            )
        }
        if (editing && target != null) {
            EqualizerPlot(confirmed, preview)
        } else if (confirmedBands != null) {
            EqualizerPlot(confirmed, confirmedBands)
        }
        if (capabilitiesKnown && editablePresets.isNotEmpty()) {
            TextButton(
                onClick = {
                    when {
                        editing -> {
                            editing = false
                            chosenCopyTarget = null
                        }

                        currentCustom != null -> editing = true

                        else -> choosingTarget = true
                    }
                },
                enabled = enabled
            ) {
                val label = when {
                    editing -> R.string.eq_settings_hide
                    currentCustom != null -> R.string.studio_eq_edit_bands
                    else -> R.string.studio_eq_choose_copy_slot
                }
                Text(stringResource(label))
            }
        }
        if (choosingTarget) {
            PresetPicker(
                title = R.string.studio_eq_choose_copy_slot,
                presets = editablePresets,
                selectedPreset = chosenCopyTarget,
                enabled = enabled,
                onDismiss = { choosingTarget = false },
                onSelect = { preset ->
                    chosenCopyTarget = preset
                    editing = true
                    choosingTarget = false
                }
            )
        }
        if (editing && target != null && capabilitiesKnown) {
            Text(
                stringResource(R.string.studio_eq_auto_target, presetName(target)),
                style = MaterialTheme.typography.bodySmall
            )
            if (confirmedBands == null) {
                Text(
                    stringResource(R.string.studio_eq_flat_preview),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            confirmed.frequencies.forEachIndexed { index, hz ->
                EqualizerBand(
                    frequency = hz,
                    signedLevel = preview[index] - center,
                    min = -center,
                    max = confirmed.maxLevel - center,
                    enabled = enabled,
                    onChange = { level ->
                        preview = preview.toMutableList().apply { set(index, level + center) }
                    },
                    onFinished = {
                        if (enabled && preview != startingBands) onApplyBands(target, preview)
                    }
                )
            }
        }
    }
}

@Composable
private fun PresetPicker(
    title: Int,
    presets: List<Int>,
    selectedPreset: Int?,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            LazyColumn(
                Modifier.heightIn(max = 360.dp).selectableGroup()
            ) {
                items(presets.size) { index ->
                    val preset = presets[index]
                    ChoiceRow(
                        text = presetName(preset),
                        selected = selectedPreset == preset,
                        enabled = enabled,
                        onClick = { onSelect(preset) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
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
