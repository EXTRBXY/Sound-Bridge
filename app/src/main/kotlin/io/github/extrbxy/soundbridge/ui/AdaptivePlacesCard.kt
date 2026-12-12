package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.adaptive.PlaceRuntime
import io.github.extrbxy.soundbridge.adaptive.PlaceStore
import io.github.extrbxy.soundbridge.adaptive.SavedPlace
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings

@Composable
internal fun AdaptivePlacesCard(runtime: PlaceRuntime, onPreciseLocation: (() -> Unit) -> Unit) {
    val config = runtime.config
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    StudioCard {
        Text(stringResource(R.string.adaptive_places), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.adaptive_places_privacy))
        SettingSwitch(
            R.string.adaptive_places_enabled,
            config.enabled,
            config.places.isNotEmpty() && !runtime.capturing
        ) { enabled ->
            if (enabled) {
                onPreciseLocation {
                    runtime.setEnabled(true)
                }
            } else {
                runtime.setEnabled(false)
            }
        }
        if (config.places.isNotEmpty()) {
            Choice(
                R.string.adaptive_places_outside,
                config.outsideMode,
                listOf(null) + AmbientMode.entries,
                { it?.label() ?: R.string.adaptive_places_keep },
                !runtime.capturing,
                runtime::setOutsideMode
            )
            for (place in config.places) {
                val rule = place.rule
                Text(
                    stringResource(
                        R.string.adaptive_places_list_entry,
                        place.label,
                        stringResource(rule.mode.label()),
                        rule.radiusMeters
                    )
                )
                if (rule.transparency != null) {
                    Text(
                        if (rule.transparency.automatic) {
                            stringResource(R.string.adaptive_auto_saved)
                        } else {
                            stringResource(R.string.adaptive_level_saved, rule.transparency.level)
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { editingId = rule.id }, enabled = !runtime.capturing) {
                        Text(stringResource(R.string.adaptive_place_edit))
                    }
                    TextButton(
                        onClick = {
                            if (editingId == rule.id) editingId = null
                            runtime.remove(rule.id)
                        },
                        enabled = !runtime.capturing
                    ) {
                        Text(stringResource(R.string.adaptive_places_remove, place.label))
                    }
                }
                if (editingId == rule.id) {
                    key(rule.id) {
                        PlaceRuleEditor(
                            edited = place,
                            capturing = runtime.capturing,
                            onCancel = { editingId = null }
                        ) { name, radius, mode, transparency ->
                            runtime.editRule(rule.id, name, radius, mode, transparency)
                            editingId = null
                        }
                    }
                }
            }
        }
        if (editingId == null && config.places.size < PlaceStore.MAX_PLACES) {
            HorizontalDivider()
            PlaceRuleEditor(edited = null, capturing = runtime.capturing, onCancel = {}) {
                    name,
                    radius,
                    mode,
                    transparency
                ->
                onPreciseLocation { runtime.addHere(name, radius, mode, transparency) }
            }
        }
    }
}

@Composable
private fun PlaceRuleEditor(
    edited: SavedPlace?,
    capturing: Boolean,
    onCancel: () -> Unit,
    onSave: (String, Int, AmbientMode, AmbientSettings?) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(edited?.label.orEmpty()) }
    var mode by rememberSaveable {
        mutableStateOf(edited?.rule?.mode ?: AmbientMode.NOISE_CANCELLING)
    }
    var radius by rememberSaveable { mutableStateOf(edited?.rule?.radiusMeters ?: 250) }
    var customize by rememberSaveable { mutableStateOf(edited?.rule?.transparency != null) }
    var transparency by rememberSaveable(stateSaver = transparencySaver) {
        mutableStateOf(
            edited?.rule?.transparency
                ?: AmbientSettings(10, false, false, AmbientSensitivity.STANDARD)
        )
    }
    Text(
        stringResource(
            if (edited ==
                null
            ) {
                R.string.adaptive_place_new
            } else {
                R.string.adaptive_place_edit
            }
        ),
        style = MaterialTheme.typography.titleMedium
    )
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.filterNot(Char::isISOControl).take(60) },
        label = { Text(stringResource(R.string.adaptive_places_name)) },
        enabled = !capturing,
        singleLine = true
    )
    Choice(
        R.string.adaptive_places_mode,
        mode,
        AmbientMode.entries,
        { it.label() },
        !capturing
    ) { mode = it }
    if (mode == AmbientMode.AMBIENT_SOUND) {
        SettingSwitch(
            R.string.adaptive_customize_transparency,
            customize,
            !capturing
        ) {
            customize = it
        }
        if (customize) {
            AmbientControls(
                confirmed = transparency,
                enabled = !capturing,
                onApply = { _, value -> transparency = value },
                settingsIssue = null
            )
        }
    }
    Choice(
        R.string.adaptive_places_radius,
        radius,
        listOf(150, 250, 500),
        {
            when (it) {
                150 -> R.string.adaptive_radius_small
                500 -> R.string.adaptive_radius_large
                else -> R.string.adaptive_radius_medium
            }
        },
        !capturing
    ) { radius = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            enabled = name.isNotBlank() && !capturing,
            onClick = {
                onSave(
                    name.trim(),
                    radius,
                    mode,
                    transparency.takeIf { customize && mode == AmbientMode.AMBIENT_SOUND }
                )
            }
        ) {
            val label = when {
                edited != null -> R.string.adaptive_place_save_edits
                capturing -> R.string.adaptive_places_capturing
                else -> R.string.adaptive_places_save
            }
            Text(stringResource(label))
        }
        if (edited != null) {
            TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
        }
    }
}

private val transparencySaver = listSaver<AmbientSettings, Any>(
    save = { listOf(it.level, it.voiceFocus, it.automatic, it.sensitivity.name) },
    restore = {
        AmbientSettings(
            it[0] as Int,
            it[1] as Boolean,
            it[2] as Boolean,
            AmbientSensitivity.valueOf(it[3] as String)
        )
    }
)
