package io.github.extrbxy.soundbridge.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.ButtonCycle
import io.github.extrbxy.soundbridge.device.ControlChange
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.ConversationSensitivity
import io.github.extrbxy.soundbridge.device.ConversationTimeout
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.PowerMode
import io.github.extrbxy.soundbridge.device.ProbeState
import java.util.Locale

@Composable
internal fun DeviceControlsCard(
    section: StudioTile,
    state: ProbeState,
    openingSony: Boolean,
    onChange: (ControlChange) -> Unit
) {
    if (state.status != ControlStatus.READY) return
    val enabled = !openingSony && !state.pending
    val settings = state.headphoneStatus.controls
    val toggle = when (section) {
        StudioTile.TOUCH -> HeadphoneToggle.TOUCH
        StudioTile.AUTO_PAUSE -> HeadphoneToggle.AUTO_PAUSE
        StudioTile.HEAD_GESTURES -> HeadphoneToggle.HEAD_GESTURES
        StudioTile.SIDETONE -> HeadphoneToggle.SIDETONE
        else -> null
    }
    if (toggle != null) {
        val value = settings.toggles[toggle] ?: return
        StudioCard {
            SettingSwitch(toggle.label(), value, enabled) {
                onChange(ControlChange.Toggle(toggle, it))
            }
            val hint = when (toggle) {
                HeadphoneToggle.TOUCH -> R.string.studio_touch_hint
                HeadphoneToggle.AUTO_PAUSE -> R.string.studio_auto_pause_hint
                HeadphoneToggle.HEAD_GESTURES -> R.string.studio_gesture_hint
                HeadphoneToggle.SIDETONE -> R.string.studio_sidetone_hint
                else -> null
            }
            if (hint != null) {
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    when (section) {
        StudioTile.VOICE -> {
            val guidance = settings.toggles[HeadphoneToggle.VOICE_GUIDANCE]
            if (guidance == null && settings.voiceLanguageTag == null &&
                settings.voiceVolume == null
            ) {
                return
            }
            StudioCard {
                if (guidance != null) {
                    SettingSwitch(R.string.studio_voice_enabled, guidance, enabled) {
                        onChange(ControlChange.Toggle(HeadphoneToggle.VOICE_GUIDANCE, it))
                    }
                }
                settings.voiceLanguageTag?.let { tag ->
                    val locale = LocalConfiguration.current.locales[0]
                    val language = Locale.forLanguageTag(tag).getDisplayName(locale)
                    Text(
                        stringResource(R.string.voice_language_current, language),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                settings.voiceVolume?.let { volume ->
                    Choice(
                        R.string.voice_volume,
                        volume,
                        (-2..2).toList(),
                        ::voiceVolumeLabel,
                        enabled
                    ) { onChange(ControlChange.VoiceVolume(it)) }
                }
            }
        }

        StudioTile.BUTTON_CYCLE -> {
            val cycle = settings.buttonCycle ?: return
            StudioCard {
                Text(stringResource(R.string.studio_button_single_press))
                Choice(
                    R.string.studio_button_modes,
                    cycle,
                    ButtonCycle.entries,
                    ButtonCycle::label,
                    enabled
                ) { onChange(ControlChange.Cycle(it)) }
            }
        }

        StudioTile.AUTO_POWER -> {
            val mode = settings.powerMode ?: return
            StudioCard {
                Choice(R.string.auto_power, mode, PowerMode.entries, PowerMode::label, enabled) {
                    onChange(ControlChange.Power(it))
                }
            }
        }

        else -> Unit
    }

    if (section != StudioTile.SPEAK_TO_CHAT) return
    val talking = settings.toggles[HeadphoneToggle.SPEAK_TO_CHAT]
    if (talking != null) {
        StudioCard {
            SettingSwitch(R.string.speak_to_chat, talking, enabled) {
                onChange(ControlChange.Toggle(HeadphoneToggle.SPEAK_TO_CHAT, it))
            }
            Text(
                stringResource(R.string.studio_chat_hint),
                style = MaterialTheme.typography.bodySmall
            )
            if (talking) {
                settings.sensitivity?.let { sensitivity ->
                    Choice(
                        R.string.conversation_sensitivity,
                        sensitivity,
                        ConversationSensitivity.entries,
                        ConversationSensitivity::label,
                        enabled
                    ) { onChange(ControlChange.Sensitivity(it)) }
                }
                settings.timeout?.let { timeout ->
                    Choice(
                        R.string.conversation_timeout,
                        timeout,
                        ConversationTimeout.entries,
                        ConversationTimeout::label,
                        enabled
                    ) { onChange(ControlChange.Timeout(it)) }
                }
            }
        }
    }
}

@Composable
internal fun SettingSwitch(
    @StringRes label: Int,
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit
) {
    val title = stringResource(label)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (LocalStudioTile.current?.title == label && !LocalStudioNested.current) {
            StudioHeading(label, Modifier.weight(1f))
        } else {
            Text(title, modifier = Modifier.weight(1f))
        }
        Switch(
            checked = checked,
            onCheckedChange = change,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = title }
        )
    }
}

@Composable
internal fun <T> Choice(
    @StringRes title: Int,
    current: T,
    options: List<T>,
    label: (T) -> Int,
    enabled: Boolean,
    onChange: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    if (options.size == 2) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
    } else {
        val summary =
            stringResource(
                R.string.studio_choice_summary,
                stringResource(title),
                stringResource(label(current))
            )
        val expansion =
            stringResource(
                if (expanded) R.string.studio_layout_expanded else R.string.studio_layout_collapsed
            )
        TextButton(
            enabled = enabled || expanded,
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
                stateDescription =
                    expansion
            }
        ) {
            Text(summary, Modifier.weight(1f))
            Icon(
                painterResource(
                    if (expanded) R.drawable.ic_studio_collapse else R.drawable.ic_studio_expand
                ),
                contentDescription = null
            )
        }
    }
    if (options.size == 2 || expanded) {
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            options.forEach { value ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(
                            selected = current == value,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = {
                                expanded = false
                                if (current != value) onChange(value)
                            }
                        ).heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = current == value, onClick = null, enabled = enabled)
                    Text(stringResource(label(value)))
                }
            }
        }
    }
}

private fun HeadphoneToggle.label(): Int = when (this) {
    HeadphoneToggle.TOUCH -> R.string.touch_panel
    HeadphoneToggle.AUTO_PAUSE -> R.string.auto_pause
    HeadphoneToggle.HEAD_GESTURES -> R.string.head_gestures
    HeadphoneToggle.SIDETONE -> R.string.sidetone
    HeadphoneToggle.SPEAK_TO_CHAT -> R.string.speak_to_chat
    HeadphoneToggle.VOICE_GUIDANCE -> R.string.voice_guidance
    HeadphoneToggle.MULTIPOINT -> R.string.bluetooth_connections
}

private fun ButtonCycle.label(): Int = when (this) {
    ButtonCycle.ALL -> R.string.button_cycle_all
    ButtonCycle.NC_AMBIENT -> R.string.button_cycle_nc_ambient
    ButtonCycle.NC_OFF -> R.string.button_cycle_nc_off
    ButtonCycle.AMBIENT_OFF -> R.string.button_cycle_ambient_off
}

private fun PowerMode.label(): Int = when (this) {
    PowerMode.WHEN_REMOVED -> R.string.power_when_removed
    PowerMode.OFF -> R.string.studio_power_no_auto
}

private fun ConversationSensitivity.label(): Int = when (this) {
    ConversationSensitivity.AUTO -> R.string.dsee_auto
    ConversationSensitivity.HIGH -> R.string.conversation_high
    ConversationSensitivity.LOW -> R.string.conversation_low
}

private fun ConversationTimeout.label(): Int = when (this) {
    ConversationTimeout.SHORT -> R.string.conversation_short
    ConversationTimeout.STANDARD -> R.string.conversation_standard
    ConversationTimeout.LONG -> R.string.conversation_long
    ConversationTimeout.MANUAL -> R.string.conversation_manual
}

private fun voiceVolumeLabel(level: Int): Int = when (level) {
    -2 -> R.string.voice_quietest
    -1 -> R.string.voice_quieter
    1 -> R.string.voice_louder
    2 -> R.string.voice_loudest
    else -> R.string.voice_normal
}
