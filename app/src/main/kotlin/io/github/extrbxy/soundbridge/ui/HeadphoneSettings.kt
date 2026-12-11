package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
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
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.EqualizerState
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.SettingsIssue
import kotlin.math.roundToInt

@Composable
internal fun HeadphoneSettings(
    state: ProbeState,
    onBack: () -> Unit,
    onLoad: () -> Unit,
    onEnableAmbient: () -> Unit,
    onApplyAmbient: (AmbientSettings) -> Unit,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit
) {
    val ready = state.status == ControlStatus.READY
    val enabled = ready && !state.pending && !state.settingsPending
    var initialReadRequested by remember(ready, state.selection.target) { mutableStateOf(false) }
    LaunchedEffect(enabled, initialReadRequested) {
        if (enabled && !initialReadRequested) {
            initialReadRequested = true
            onLoad()
        }
    }

    TextButton(onClick = onBack) { Text(stringResource(R.string.back_to_home)) }
    Text(
        stringResource(R.string.headphone_settings_title),
        style = MaterialTheme.typography.headlineMedium
    )

    if (!ready) {
        Text(stringResource(R.string.headphone_settings_connect))
        return
    }

    if (state.settingsPending) LinearProgressIndicator(Modifier.fillMaxWidth())

    val issue = when (state.settingsIssue) {
        SettingsIssue.UNAVAILABLE -> R.string.headphone_settings_unavailable
        SettingsIssue.REJECTED -> R.string.headphone_settings_rejected
        SettingsIssue.FAILED -> R.string.headphone_settings_failed
        null -> null
    }
    if (issue != null) {
        Text(
            stringResource(issue),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }

    AmbientSettingsCard(
        confirmed = state.ambientSettings,
        ambientMode = state.mode == AmbientMode.AMBIENT_SOUND,
        enabled = enabled,
        onEnableAmbient = onEnableAmbient,
        onApply = onApplyAmbient
    )
    EqualizerCard(state.equalizer, enabled, onApplyPreset, onApplyBands)
    TextButton(onClick = onLoad, enabled = enabled) {
        Text(stringResource(R.string.headphone_settings_refresh))
    }
}

@Composable
private fun AmbientSettingsCard(
    confirmed: AmbientSettings?,
    ambientMode: Boolean,
    enabled: Boolean,
    onEnableAmbient: () -> Unit,
    onApply: (AmbientSettings) -> Unit
) {
    SettingsCard(R.string.mode_ambient) {
        if (!ambientMode) {
            Text(stringResource(R.string.ambient_settings_activate))
            TextButton(onClick = onEnableAmbient, enabled = enabled) {
                Text(stringResource(R.string.mode_ambient))
            }
        } else if (confirmed != null) {
            AmbientControls(confirmed, enabled, onApply)
        } else {
            Text(stringResource(R.string.headphone_settings_not_read))
        }
    }
}

@Composable
private fun AmbientControls(
    confirmed: AmbientSettings,
    enabled: Boolean,
    onApply: (AmbientSettings) -> Unit
) {
    var draft by remember(confirmed) { mutableStateOf(confirmed) }
    SettingSwitch(
        title = stringResource(R.string.ambient_settings_automatic),
        checked = draft.automatic,
        enabled = enabled,
        onChange = { draft = draft.copy(automatic = it) }
    )
    if (draft.automatic) {
        Text(stringResource(R.string.ambient_settings_sensitivity))
        Column(Modifier.selectableGroup()) {
            AmbientSensitivity.entries.forEach { sensitivity ->
                ChoiceRow(
                    text = stringResource(sensitivity.label()),
                    selected = draft.sensitivity == sensitivity,
                    enabled = enabled,
                    onClick = { draft = draft.copy(sensitivity = sensitivity) }
                )
            }
        }
    } else {
        val label = stringResource(R.string.ambient_settings_level)
        Text(stringResource(R.string.ambient_settings_level_value, draft.level))
        Slider(
            value = draft.level.coerceIn(1, 20).toFloat(),
            onValueChange = { draft = draft.copy(level = it.roundToInt()) },
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = draft.level.toString()
            },
            enabled = enabled,
            valueRange = 1f..20f,
            steps = 18
        )
    }
    SettingSwitch(
        title = stringResource(R.string.ambient_settings_focus_voice),
        checked = draft.voiceFocus,
        enabled = enabled,
        onChange = { draft = draft.copy(voiceFocus = it) }
    )
    val effectiveDraft = if (draft.automatic) {
        draft.copy(level = confirmed.level)
    } else {
        draft.copy(sensitivity = confirmed.sensitivity)
    }
    ApplyControls(
        enabled = enabled && effectiveDraft != confirmed,
        onApply = { onApply(effectiveDraft) },
        onReset = { draft = confirmed }
    )
}

@Composable
private fun EqualizerCard(
    confirmed: EqualizerState?,
    enabled: Boolean,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit
) {
    SettingsCard(R.string.eq_settings_title) {
        if (confirmed == null) {
            Text(stringResource(R.string.headphone_settings_not_read))
            return@SettingsCard
        }
        var choosing by remember { mutableStateOf(false) }
        var editing by remember(confirmed.preset) { mutableStateOf(false) }
        var draft by remember(confirmed) { mutableStateOf(confirmed.bands) }
        val hasBands = draft.isNotEmpty() && confirmed.frequencies.size == draft.size &&
            confirmed.maxLevel > 0
        val editablePresets = confirmed.supportedPresets.filter { it in 0xa0..0xa4 }.distinct()
        val defaultCustomPreset = confirmed.customPreset?.takeIf(editablePresets::contains)
            ?: editablePresets.firstOrNull()
        var targetPreset by remember(confirmed.preset, editablePresets) {
            mutableStateOf(defaultCustomPreset)
        }
        var choosingTarget by remember { mutableStateOf(false) }
        val canEdit = targetPreset != null && hasBands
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
                    onApplyPreset(preset)
                }
            )
        }
        if (!hasBands && confirmed.bands.isEmpty() && targetPreset != null &&
            confirmed.frequencies.isNotEmpty() && confirmed.maxLevel > 0
        ) {
            TextButton(
                onClick = {
                    draft = List(confirmed.frequencies.size) { confirmed.maxLevel / 2 }
                    editing = true
                },
                enabled = enabled
            ) {
                Text(stringResource(R.string.eq_settings_flat_draft))
            }
        }
        if (hasBands) {
            TextButton(onClick = { editing = !editing }, enabled = enabled) {
                Text(
                    stringResource(
                        if (editing) R.string.eq_settings_hide else R.string.eq_settings_bands
                    )
                )
            }
        }
        if (editing && hasBands) {
            val center = confirmed.maxLevel / 2
            confirmed.frequencies.forEachIndexed { index, hz ->
                EqualizerBand(
                    frequency = hz,
                    signedLevel = draft[index] - center,
                    min = -center,
                    max = confirmed.maxLevel - center,
                    enabled = enabled && canEdit,
                    onChange = { level ->
                        draft = draft.toMutableList().apply { set(index, level + center) }
                    }
                )
            }
            if (canEdit) {
                val custom = requireNotNull(targetPreset)
                if (editablePresets.size > 1) {
                    TextButton(onClick = { choosingTarget = true }, enabled = enabled) {
                        Text(stringResource(R.string.eq_settings_choose_target))
                    }
                }
                if (choosingTarget) {
                    PresetPicker(
                        title = R.string.eq_settings_choose_target,
                        presets = editablePresets,
                        selectedPreset = custom,
                        enabled = enabled,
                        onDismiss = { choosingTarget = false },
                        onSelect = { preset ->
                            targetPreset = preset
                            choosingTarget = false
                        }
                    )
                }
                Text(
                    stringResource(R.string.eq_settings_apply_target, presetName(custom)),
                    style = MaterialTheme.typography.bodySmall
                )
                ApplyControls(
                    enabled = enabled && (draft != confirmed.bands || custom != confirmed.preset),
                    onApply = { onApplyBands(custom, draft) },
                    onReset = {
                        draft = confirmed.bands
                        targetPreset = defaultCustomPreset
                    },
                    resetEnabled = enabled &&
                        (draft != confirmed.bands || custom != defaultCustomPreset)
                )
            }
        }
    }
}

@Composable
private fun PresetPicker(
    title: Int,
    presets: List<Int>,
    selectedPreset: Int,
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
    onChange: (Int) -> Unit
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
private fun SettingsCard(title: Int, contents: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
            contents()
        }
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
private fun ApplyControls(
    enabled: Boolean,
    onApply: () -> Unit,
    onReset: () -> Unit,
    resetEnabled: Boolean = enabled
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onApply, enabled = enabled) {
            Text(stringResource(R.string.headphone_settings_apply))
        }
        TextButton(onClick = onReset, enabled = resetEnabled) {
            Text(stringResource(R.string.headphone_settings_reset_draft))
        }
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
