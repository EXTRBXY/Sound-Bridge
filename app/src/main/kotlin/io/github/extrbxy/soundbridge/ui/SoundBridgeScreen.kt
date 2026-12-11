package io.github.extrbxy.soundbridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.DeviceTarget
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.device.ProbeState

@Composable
internal fun SoundBridgeScreen(
    state: ProbeState,
    pairedDevices: List<DeviceTarget>?,
    openingSony: Boolean,
    requestingTile: Boolean,
    onChooseDevice: () -> Unit,
    onDismissDevices: () -> Unit,
    onSelectDevice: (DeviceTarget) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onMode: (AmbientMode) -> Unit,
    onAddCycleTile: () -> Unit,
    onAddPickerTile: () -> Unit,
    onOpenSony: () -> Unit,
    onLoadSettings: () -> Unit,
    onApplyAmbient: (AmbientSettings) -> Unit,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit,
    versionSection: @Composable () -> Unit
) {
    var showTiles by rememberSaveable { mutableStateOf(false) }
    var showAudio by rememberSaveable { mutableStateOf(false) }
    val screenScroll = rememberScrollState()
    LaunchedEffect(showTiles, showAudio) { screenScroll.scrollTo(0) }
    BackHandler(enabled = showTiles || showAudio) {
        showTiles = false
        showAudio = false
    }
    SoundBridgeTheme {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth()
                        .verticalScroll(screenScroll).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    if (showTiles) {
                        TileSettings(
                            requestingTile,
                            { showTiles = false },
                            onAddCycleTile,
                            onAddPickerTile
                        )
                    } else if (showAudio) {
                        HeadphoneSettings(
                            state = state,
                            onBack = { showAudio = false },
                            onLoad = onLoadSettings,
                            onEnableAmbient = { onMode(AmbientMode.AMBIENT_SOUND) },
                            onApplyAmbient = onApplyAmbient,
                            onApplyPreset = onApplyPreset,
                            onApplyBands = onApplyBands
                        )
                    } else {
                        ScreenTitle()
                        DeviceCard(state, openingSony, onChooseDevice, onConnect, onDisconnect)
                        ModeControls(state, openingSony, onMode)
                        Card(onClick = { showAudio = true }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(
                                    stringResource(R.string.headphone_settings_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    stringResource(R.string.headphone_settings_summary),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        Card(onClick = { showTiles = true }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(
                                    stringResource(R.string.tile_settings_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    stringResource(R.string.tile_settings_summary),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        TextButton(
                            onClick = onOpenSony,
                            enabled = !openingSony && state.selection.pause != Pause.SONY_HANDOFF
                        ) {
                            Text(stringResource(R.string.open_sony))
                        }
                        versionSection()
                    }
                }
            }
        }
        if (pairedDevices != null) {
            DevicePicker(pairedDevices, state.selection.target, onDismissDevices, onSelectDevice)
        }
    }
}

@Composable
private fun ScreenTitle() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ModeIcon(R.drawable.ic_soundbridge, selected = true)
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun DeviceCard(
    state: ProbeState,
    openingSony: Boolean,
    onChooseDevice: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val target = state.selection.target
    val connected = state.status == ControlStatus.READY
    val connecting = state.status == ControlStatus.CONNECTING
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (target != null) {
                Text(target.label, style = MaterialTheme.typography.titleLarge)
            }
            ConnectionFeedback(state)
            Button(onClick = onChooseDevice, enabled = !openingSony) {
                Text(stringResource(R.string.select_device))
            }
            if (target != null) {
                TextButton(
                    onClick = if (connected || connecting) onDisconnect else onConnect,
                    enabled = !openingSony
                ) {
                    val action = when {
                        connected || connecting -> R.string.disconnect_device
                        state.selection.pause == Pause.SONY_HANDOFF -> R.string.return_control
                        else -> R.string.connect_device
                    }
                    Text(stringResource(action))
                }
            }
        }
    }
}

@Composable
private fun ConnectionFeedback(state: ProbeState) {
    val colors = MaterialTheme.colorScheme
    val connected = state.status == ControlStatus.READY
    val waiting = state.status == ControlStatus.CONNECTING || state.pending
    val timing = state.lastSwitchMillis
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(state.statusLabel()),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (connected &&
                state.issue == null
            ) {
                colors.primary
            } else {
                colors.onSurfaceVariant
            }
        )
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (waiting) LinearProgressIndicator(Modifier.fillMaxSize())
        }
        Text(
            if (connected && timing != null) stringResource(R.string.switch_timing, timing) else "",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ModeControls(state: ProbeState, openingSony: Boolean, onMode: (AmbientMode) -> Unit) {
    val ready = state.status == ControlStatus.READY
    val enabled = ready && !state.pending && !state.settingsPending && !openingSony
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.mode_picker_title),
            style = MaterialTheme.typography.titleLarge
        )
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AmbientMode.entries.forEach { mode ->
                val selected = ready && mode == state.mode
                val colors = MaterialTheme.colorScheme
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
                    contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface
                ) {
                    Row(
                        Modifier.fillMaxWidth().selectable(
                            selected = selected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { if (!selected) onMode(mode) }
                        ).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ModeIcon(mode.icon(), selected)
                        Text(
                            stringResource(mode.label()),
                            modifier = Modifier.weight(1f),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                        RadioButton(selected = selected, enabled = enabled, onClick = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeIcon(icon: Int, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) colors.primary else colors.surfaceContainer,
        contentColor = if (selected) colors.onPrimary else colors.primary
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun TileSettings(
    requestingTile: Boolean,
    onBack: () -> Unit,
    onAddCycleTile: () -> Unit,
    onAddPickerTile: () -> Unit
) {
    TextButton(onClick = onBack) { Text(stringResource(R.string.back_to_home)) }
    Text(
        stringResource(R.string.tile_settings_title),
        style = MaterialTheme.typography.headlineMedium
    )
    TileCard(
        R.string.cycle_tile_title,
        R.string.cycle_tile_description,
        R.string.add_tile,
        !requestingTile,
        onAddCycleTile
    )
    TileCard(
        R.string.mode_picker_tile_label,
        R.string.picker_tile_description,
        R.string.add_mode_picker_tile,
        !requestingTile,
        onAddPickerTile
    )
}

@Composable
private fun TileCard(
    title: Int,
    description: Int,
    action: Int,
    enabled: Boolean,
    onAdd: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(description))
            Button(onClick = onAdd, enabled = enabled) { Text(stringResource(action)) }
        }
    }
}

@Composable
private fun DevicePicker(
    devices: List<DeviceTarget>,
    selected: DeviceTarget?,
    onDismiss: () -> Unit,
    onSelectDevice: (DeviceTarget) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.select_device)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp).selectableGroup()) {
                items(devices, key = DeviceTarget::address) { device ->
                    val checked = device.address == selected?.address
                    Row(
                        Modifier.fillMaxWidth().selectable(
                            selected = checked,
                            role = Role.RadioButton,
                            onClick = { onSelectDevice(device) }
                        ).heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RadioButton(selected = checked, onClick = null)
                        Text(
                            stringResource(
                                R.string.paired_device_label,
                                device.label,
                                device.address.takeLast(5)
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}
