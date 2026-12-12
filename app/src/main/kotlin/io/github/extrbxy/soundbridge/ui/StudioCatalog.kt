package io.github.extrbxy.soundbridge.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.ConnectionPriority
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.HeadphoneToggle
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.VolumeChannel
import java.util.Locale

internal enum class StudioCategory(@StringRes val title: Int) {
    SOUND(R.string.studio_category_sound),
    CONTROLS(R.string.studio_category_controls),
    DEVICES(R.string.studio_category_devices),
    RULES(R.string.studio_category_rules),
    ANDROID(R.string.studio_category_android)
}

internal val StudioTile.category: StudioCategory get() = when (this) {
    StudioTile.AMBIENT, StudioTile.EQUALIZER, StudioTile.PRESSURE, StudioTile.DSEE,
    StudioTile.LISTENING, StudioTile.SAFE_LISTENING, StudioTile.PRESSURE_HISTORY,
    StudioTile.MEDIA, StudioTile.VOLUME -> StudioCategory.SOUND

    StudioTile.TOUCH, StudioTile.AUTO_PAUSE, StudioTile.HEAD_GESTURES, StudioTile.SIDETONE,
    StudioTile.VOICE, StudioTile.BUTTON_CYCLE, StudioTile.AUTO_POWER,
    StudioTile.SPEAK_TO_CHAT -> StudioCategory.CONTROLS

    StudioTile.CONNECTION, StudioTile.DETAILS, StudioTile.MULTIPOINT, StudioTile.BLUETOOTH_PRIORITY,
    StudioTile.BLUETOOTH, StudioTile.LE_AUDIO, StudioTile.PAIRING,
    StudioTile.POWER_OFF -> StudioCategory.DEVICES

    StudioTile.PLACES, StudioTile.MOTION, StudioTile.BACKGROUND -> StudioCategory.RULES

    StudioTile.SPATIAL, StudioTile.QUICK_CYCLE, StudioTile.QUICK_PICKER, StudioTile.MAINTENANCE,
    StudioTile.UPDATES -> StudioCategory.ANDROID
}

internal fun matchingStudioTiles(
    order: List<StudioTile>,
    category: StudioCategory?,
    query: String,
    labels: Map<StudioTile, String>
): List<StudioTile> {
    fun String.normalized() = lowercase(Locale.ROOT).replace('ё', 'е')
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty).map { it.normalized() }
    return order.filter { tile ->
        (category == null || tile.category == category) &&
            words.all { word -> labels[tile].orEmpty().normalized().contains(word) }
    }
}

@Composable
internal fun StudioCatalogFilter(
    query: String,
    onQuery: (String) -> Unit,
    category: StudioCategory?,
    onCategory: (StudioCategory?) -> Unit,
    hidden: List<StudioTile>
) {
    val hasCategory = hidden.map(StudioTile::category).toSet()
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(R.string.studio_catalog_search)) },
        trailingIcon = if (query.isBlank()) {
            null
        } else {
            {
                TextButton(onClick = {
                    onQuery("")
                }) { Text(stringResource(R.string.studio_catalog_clear)) }
            }
        }
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = category == null,
            onClick = { onCategory(null) },
            label = { Text(stringResource(R.string.studio_catalog_all)) }
        )
        for (item in StudioCategory.entries.filter(hasCategory::contains)) {
            FilterChip(
                selected = item == category,
                onClick = { onCategory(item) },
                label = { Text(stringResource(item.title)) }
            )
        }
    }
}

internal enum class StudioAvailability(@StringRes val label: Int?) {
    CONTROLS(null),
    CONNECT(R.string.studio_status_no_connection),
    READING(R.string.studio_status_reading),
    NO_DATA(R.string.studio_status_no_data),
    UNSUPPORTED(R.string.studio_status_unsupported)
}

internal val StudioTile.opensDetails: Boolean get() = when (this) {
    StudioTile.LISTENING, StudioTile.SAFE_LISTENING, StudioTile.VOICE, StudioTile.BUTTON_CYCLE,
    StudioTile.AUTO_POWER, StudioTile.SPEAK_TO_CHAT, StudioTile.MULTIPOINT,
    StudioTile.BLUETOOTH_PRIORITY, StudioTile.BLUETOOTH, StudioTile.LE_AUDIO, StudioTile.SPATIAL,
    StudioTile.PAIRING, StudioTile.POWER_OFF -> true

    else -> false
}

internal val StudioTile.simpleToggle: HeadphoneToggle? get() = when (this) {
    StudioTile.TOUCH -> HeadphoneToggle.TOUCH
    StudioTile.AUTO_PAUSE -> HeadphoneToggle.AUTO_PAUSE
    StudioTile.HEAD_GESTURES -> HeadphoneToggle.HEAD_GESTURES
    StudioTile.SIDETONE -> HeadphoneToggle.SIDETONE
    else -> null
}

internal fun StudioTile.availability(state: ProbeState): StudioAvailability {
    if (!needsExtendedStatus) return StudioAvailability.CONTROLS
    if (state.status == ControlStatus.CONNECTING) return StudioAvailability.READING
    if (state.status != ControlStatus.READY) return StudioAvailability.CONNECT
    val info = state.headphoneStatus
    if (this == StudioTile.SAFE_LISTENING && info.safeListening.available == false) {
        return StudioAvailability.UNSUPPORTED
    }
    val controls = info.controls
    val media = info.media
    val supplied = when (this) {
        StudioTile.DSEE -> info.dseeAuto != null

        StudioTile.LISTENING -> info.listening.mode != null

        StudioTile.SAFE_LISTENING ->
            info.safeListening.available == true || info.safeListening.mode != null

        StudioTile.TOUCH, StudioTile.AUTO_PAUSE, StudioTile.HEAD_GESTURES, StudioTile.SIDETONE ->
            simpleToggle in controls.toggles

        StudioTile.VOICE ->
            HeadphoneToggle.VOICE_GUIDANCE in controls.toggles ||
                controls.voiceLanguageTag != null || controls.voiceVolume != null

        StudioTile.BUTTON_CYCLE -> controls.buttonCycle != null

        StudioTile.AUTO_POWER -> controls.powerMode != null

        StudioTile.SPEAK_TO_CHAT -> HeadphoneToggle.SPEAK_TO_CHAT in controls.toggles

        StudioTile.MEDIA -> media.controlAvailable

        StudioTile.VOLUME -> media.canAdjust(
            if (media.inCall ==
                true
            ) {
                VolumeChannel.CALL
            } else {
                VolumeChannel.MUSIC
            }
        )

        StudioTile.MULTIPOINT -> HeadphoneToggle.MULTIPOINT in controls.toggles

        StudioTile.BLUETOOTH_PRIORITY -> info.connectionPriority != null

        StudioTile.BLUETOOTH -> info.peers != null

        StudioTile.PAIRING -> true

        StudioTile.POWER_OFF -> info.canPowerOff

        else -> true
    }
    return if (supplied) StudioAvailability.CONTROLS else StudioAvailability.NO_DATA
}

@Composable
internal fun StudioSection(tile: StudioTile, state: ProbeState, content: @Composable () -> Unit) {
    val availability = tile.availability(state)
    CompositionLocalProvider(LocalStudioTile provides tile) {
        if (tile.opensDetails) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            StudioCard {
                StudioHeading(tile.title)
                Text(
                    availability.label?.let { stringResource(it) } ?: sectionSummary(tile, state),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StudioDisclosure(
                    R.string.studio_section_details,
                    expanded,
                    enabled = availability == StudioAvailability.CONTROLS || expanded,
                    onClick = { expanded = !expanded }
                )
                if (expanded && availability == StudioAvailability.CONTROLS) {
                    HorizontalDivider()
                    CompositionLocalProvider(LocalStudioNested provides true) { content() }
                }
            }
        } else if (availability != StudioAvailability.CONTROLS) {
            StudioStatusCard(tile.title, requireNotNull(availability.label))
        } else {
            content()
        }
    }
}

@Composable
internal fun StudioStatusCard(@StringRes title: Int, @StringRes label: Int) {
    StudioCard {
        StudioHeading(title)
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun sectionSummary(tile: StudioTile, state: ProbeState): String {
    val info = state.headphoneStatus
    val label = when (tile) {
        StudioTile.MULTIPOINT -> if (info.controls.toggles[HeadphoneToggle.MULTIPOINT] == true) {
            R.string.multipoint_on
        } else {
            R.string.multipoint_off
        }

        StudioTile.BLUETOOTH_PRIORITY -> when (info.connectionPriority) {
            ConnectionPriority.SOUND_QUALITY -> R.string.priority_quality
            ConnectionPriority.STABILITY -> R.string.priority_stability
            ConnectionPriority.LOW_LATENCY -> R.string.priority_latency
            null -> R.string.studio_status_no_data
        }

        StudioTile.SPEAK_TO_CHAT -> if (info.controls.toggles[HeadphoneToggle.SPEAK_TO_CHAT] ==
            true
        ) {
            R.string.studio_state_on
        } else {
            R.string.mode_off_short
        }

        StudioTile.PAIRING -> if (info.pairingMode == true) {
            R.string.studio_pairing_active
        } else {
            R.string.studio_pairing_inactive
        }

        StudioTile.LE_AUDIO, StudioTile.SPATIAL -> R.string.studio_managed_by_android

        else -> R.string.studio_section_controls
    }
    if (tile == StudioTile.BLUETOOTH) {
        return stringResource(
            R.string.studio_peers_count,
            info.peers.orEmpty().count {
                it.connected
            }
        )
    }
    return stringResource(label)
}
