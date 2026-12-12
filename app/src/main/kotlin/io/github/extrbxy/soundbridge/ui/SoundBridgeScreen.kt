package io.github.extrbxy.soundbridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.ControlChange
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.DeviceTarget
import io.github.extrbxy.soundbridge.device.LinkChange
import io.github.extrbxy.soundbridge.device.ListeningChange
import io.github.extrbxy.soundbridge.device.MediaAction
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.device.ProbeState
import io.github.extrbxy.soundbridge.device.SafeListeningChange
import io.github.extrbxy.soundbridge.device.VolumeChannel

private enum class StudioPage { HOME, EQUALIZER }

@Composable
internal fun SoundBridgeScreen(
    state: ProbeState,
    pairedDevices: List<DeviceTarget>?,
    openingSony: Boolean,
    requestingTile: Boolean,
    studioLayout: StudioLayout,
    onLayout: (StudioLayout) -> Unit,
    onChooseDevice: () -> Unit,
    onDismissDevices: () -> Unit,
    onSelectDevice: (DeviceTarget) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onMode: (AmbientMode) -> Unit,
    onAddCycleTile: () -> Unit,
    onAddPickerTile: () -> Unit,
    onOpenSony: () -> Unit,
    onOpenSonyGuide: (SonyGuide) -> Unit,
    onPressureVisible: (visible: Boolean, record: Boolean) -> Unit,
    onReadPressure: () -> Unit,
    onLoadSettings: () -> Unit,
    onDsee: (Boolean) -> Unit,
    onControlChanged: (ControlChange) -> Unit,
    onMediaAction: (MediaAction) -> Unit,
    onVolume: (VolumeChannel, Int) -> Unit,
    onLinkChange: (LinkChange) -> Unit,
    onPlaybackSource: (String) -> Unit,
    onConnectPeer: (String) -> Unit,
    onPairingMode: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onListening: (ListeningChange) -> Unit,
    onSafeListening: (SafeListeningChange) -> Unit,
    onPowerOff: () -> Unit,
    onControlsVisible: (Boolean) -> Unit,
    onApplyAmbient: (AmbientSettings, AmbientSettings) -> Unit,
    onApplyPreset: (Int) -> Unit,
    onApplyBands: (Int, List<Int>) -> Unit,
    placesSection: @Composable () -> Unit,
    motionSection: @Composable () -> Unit,
    backgroundSection: @Composable () -> Unit,
    pressureJournalSection: @Composable () -> Unit,
    versionSection: @Composable (showDetails: Boolean, showPrompt: Boolean) -> Unit
) {
    var page by rememberSaveable { mutableStateOf(StudioPage.HOME) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var additionalExpanded by rememberSaveable { mutableStateOf(false) }
    val screenScroll = rememberScrollState()
    val equalizerScroll = rememberScrollState()
    LaunchedEffect(page) { if (page == StudioPage.EQUALIZER) equalizerScroll.scrollTo(0) }
    BackHandler(enabled = page != StudioPage.HOME || editing) {
        if (editing) editing = false else page = StudioPage.HOME
    }
    val displayedSections = if (page == StudioPage.HOME && !editing) {
        studioLayout.visible + if (additionalExpanded) studioLayout.hidden else emptyList()
    } else {
        emptyList()
    }
    val controlsVisible = displayedSections.any { it.needsExtendedStatus }
    LifecycleResumeEffect(controlsVisible) {
        if (controlsVisible) onControlsVisible(true)
        onPauseOrDispose { if (controlsVisible) onControlsVisible(false) }
    }
    val card: @Composable (StudioTile, Boolean) -> Unit = { tile, pinned ->
        when (tile) {
            StudioTile.CONNECTION -> DeviceCard(
                state,
                openingSony,
                onChooseDevice,
                onConnect,
                onDisconnect,
                showActions = true
            )

            StudioTile.AMBIENT -> ModeControls(state, openingSony, onMode, onApplyAmbient)

            StudioTile.EQUALIZER -> EqualizerOverview(state, onOpen = {
                page = StudioPage.EQUALIZER
            })

            StudioTile.PRESSURE -> SoundPressureCard(
                state,
                { onPressureVisible(it, pinned) },
                onReadPressure
            )

            StudioTile.DETAILS -> HeadphoneDetails(state)

            StudioTile.DSEE -> DseeCard(state, openingSony, onDsee)

            StudioTile.LISTENING -> ListeningCard(state, openingSony, onListening)

            StudioTile.SPATIAL -> SpatialAudioCard(onOpenSoundSettings, onOpenBluetooth)

            StudioTile.SAFE_LISTENING -> SafeListeningCard(
                state.headphoneStatus.safeListening.takeIf { state.status == ControlStatus.READY },
                !state.pending && !state.settingsPending && !openingSony,
                onSafeListening
            )

            StudioTile.PRESSURE_HISTORY -> pressureJournalSection()

            StudioTile.TOUCH, StudioTile.AUTO_PAUSE, StudioTile.HEAD_GESTURES, StudioTile.SIDETONE,
            StudioTile.VOICE, StudioTile.BUTTON_CYCLE, StudioTile.AUTO_POWER,
            StudioTile.SPEAK_TO_CHAT -> DeviceControlsCard(
                tile,
                state,
                openingSony,
                onControlChanged
            )

            StudioTile.MEDIA, StudioTile.VOLUME, StudioTile.MULTIPOINT,
            StudioTile.BLUETOOTH_PRIORITY, StudioTile.BLUETOOTH -> MediaAndConnectionCards(
                state,
                openingSony,
                when (tile) {
                    StudioTile.MEDIA -> MediaCardContent.PLAYBACK
                    StudioTile.VOLUME -> MediaCardContent.VOLUME
                    StudioTile.MULTIPOINT -> MediaCardContent.MULTIPOINT
                    StudioTile.BLUETOOTH_PRIORITY -> MediaCardContent.PRIORITY
                    else -> MediaCardContent.PEERS
                },
                onMediaAction,
                onVolume,
                onLinkChange,
                onPlaybackSource,
                onConnectPeer
            )

            StudioTile.LE_AUDIO -> LeAudioStatusCard(
                state.selection.target,
                onOpenBluetooth,
                onOpenSonyGuide
            )

            StudioTile.PAIRING -> PairingCard(state, openingSony, onPairingMode, onOpenBluetooth)

            StudioTile.POWER_OFF -> PowerOffButton(state, openingSony, onPowerOff)

            StudioTile.PLACES -> placesSection()

            StudioTile.MOTION -> motionSection()

            StudioTile.BACKGROUND -> backgroundSection()

            StudioTile.QUICK_CYCLE -> TileCard(
                R.string.cycle_tile_title,
                R.string.cycle_tile_description,
                R.string.add_tile,
                !requestingTile,
                onAddCycleTile
            )

            StudioTile.QUICK_PICKER -> TileCard(
                R.string.mode_picker_tile_label,
                R.string.picker_tile_description,
                R.string.add_mode_picker_tile,
                !requestingTile,
                onAddPickerTile
            )

            StudioTile.MAINTENANCE -> MaintenanceCard(
                !openingSony && state.selection.pause != Pause.SONY_HANDOFF,
                onOpenSony,
                onOpenSonyGuide
            )

            StudioTile.UPDATES -> versionSection(true, false)
        }
    }

    SoundBridgeTheme {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                    if (page == StudioPage.HOME) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(
                                    if (editing) R.string.studio_layout_edit else R.string.app_name
                                ),
                                modifier = Modifier.weight(1f),
                                style = if (editing) {
                                    MaterialTheme.typography.titleLarge
                                } else {
                                    MaterialTheme.typography.headlineMedium
                                }
                            )
                            if (editing) {
                                TextButton(onClick = { editing = false }) {
                                    Text(stringResource(R.string.studio_layout_done))
                                }
                            } else {
                                IconButton(onClick = { editing = true }) {
                                    Icon(
                                        painterResource(R.drawable.ic_studio_edit),
                                        contentDescription = stringResource(
                                            R.string.studio_layout_edit
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (editing && page == StudioPage.HOME) {
                        StudioLayoutEditor(studioLayout, onLayout, Modifier.weight(1f))
                    } else {
                        Column(
                            Modifier.fillMaxWidth()
                                .verticalScroll(
                                    if (page ==
                                        StudioPage.HOME
                                    ) {
                                        screenScroll
                                    } else {
                                        equalizerScroll
                                    }
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (page == StudioPage.EQUALIZER) {
                                TextButton(onClick = { page = StudioPage.HOME }) {
                                    Text(stringResource(R.string.back_to_home))
                                }
                                EqualizerSettings(
                                    state,
                                    onLoadSettings,
                                    onApplyPreset,
                                    onApplyBands
                                )
                            } else {
                                SettingsFeedback(state)
                                for (tile in studioLayout.visible) {
                                    key(tile) {
                                        val disconnected = state.status != ControlStatus.READY
                                        if (tile.needsExtendedStatus && disconnected &&
                                            tile != StudioTile.DETAILS
                                        ) {
                                            StudioCard {
                                                Text(
                                                    stringResource(tile.title),
                                                    style = MaterialTheme.typography.titleLarge
                                                )
                                                Text(
                                                    stringResource(
                                                        R.string.studio_layout_connect_to_use
                                                    )
                                                )
                                            }
                                        } else {
                                            card(tile, true)
                                        }
                                    }
                                }
                                if (studioLayout.hidden.isNotEmpty()) {
                                    AdditionalSectionsToggle(
                                        additionalExpanded,
                                        onToggle = { additionalExpanded = !additionalExpanded }
                                    )
                                    if (additionalExpanded) {
                                        for (tile in studioLayout.hidden) {
                                            key(tile) { card(tile, false) }
                                        }
                                        AdditionalSectionsToggle(
                                            expanded = true,
                                            onToggle = { additionalExpanded = false }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // The global update prompt is independent of the card placement.
        versionSection(false, true)
        if (pairedDevices != null) {
            DevicePicker(pairedDevices, state.selection.target, onDismissDevices, onSelectDevice)
        }
    }
}

@Composable
private fun AdditionalSectionsToggle(expanded: Boolean, onToggle: () -> Unit) {
    val stateLabel = stringResource(
        if (expanded) R.string.studio_layout_expanded else R.string.studio_layout_collapsed
    )
    OutlinedButton(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = stateLabel }
    ) {
        Text(
            stringResource(R.string.studio_layout_additional),
            modifier = Modifier.weight(1f)
        )
        Icon(
            painterResource(
                if (expanded) R.drawable.ic_studio_collapse else R.drawable.ic_studio_expand
            ),
            contentDescription = null
        )
    }
}

@Composable
private fun DeviceCard(
    state: ProbeState,
    openingSony: Boolean,
    onChooseDevice: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    showActions: Boolean = false
) {
    val target = state.selection.target
    val connected = state.status == ControlStatus.READY
    val connecting = state.status == ControlStatus.CONNECTING
    // Connection stays ready while a command awaits confirmation. Keep its label and layout.
    val connectionLabel = if (connected && state.pending) {
        R.string.status_connected
    } else {
        state.statusLabel()
    }
    StudioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                painterResource(R.drawable.ic_studio_headphones),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (target != null) {
                    Text(target.label, style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    stringResource(connectionLabel),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (showActions && connected) {
                    val timing = state.lastSwitchMillis
                    Text(
                        if (timing == null) "" else stringResource(R.string.switch_timing, timing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(Modifier.widthIn(min = 45.dp), contentAlignment = Alignment.CenterEnd) {
                val battery = state.headphoneStatus.battery?.takeIf { connected }
                if (battery != null) {
                    val label = if (battery.charging) {
                        R.string.battery_charging
                    } else {
                        R.string.battery_percent
                    }
                    val descriptionLabel = if (battery.charging) {
                        R.string.battery_charging_desc
                    } else {
                        R.string.battery_desc
                    }
                    val description = stringResource(descriptionLabel, battery.percent)
                    Text(
                        stringResource(label, battery.percent),
                        modifier = Modifier.clearAndSetSemantics {
                            contentDescription = description
                        },
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1
                    )
                }
            }
            StudioBusyIndicator(
                busy = connecting || state.pending,
                description = if (connected && state.pending) {
                    stringResource(R.string.status_switching)
                } else {
                    null
                }
            )
        }
        if (target == null || showActions) {
            TextButton(onClick = onChooseDevice, enabled = !openingSony) {
                Text(stringResource(R.string.select_device))
            }
        }
        if (target != null && (showActions || (!connected && !connecting))) {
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

@Composable
private fun HeadphoneDetails(state: ProbeState) {
    val details = state.headphoneStatus
    StudioCard {
        Text(
            stringResource(R.string.headphone_details),
            style = MaterialTheme.typography.titleLarge
        )
        Text(stringResource(R.string.headphone_codec, details.codec?.label ?: "—"))
        Text(stringResource(R.string.headphone_firmware, details.firmware ?: "—"))
    }
}

@Composable
private fun DseeCard(state: ProbeState, openingSony: Boolean, onDsee: (Boolean) -> Unit) {
    val ready = state.status == ControlStatus.READY
    val details = state.headphoneStatus
    if (!ready || details.dseeAuto == null) return
    StudioCard {
        val auto = details.dseeAuto
        val dseeName = stringResource(R.string.headphone_dsee)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(dseeName)
                val label = when {
                    !auto -> R.string.dsee_off
                    details.dseeActive == true -> R.string.dsee_processing
                    details.dseeActive == false -> R.string.dsee_standby
                    else -> R.string.dsee_auto
                }
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = auto,
                onCheckedChange = onDsee,
                enabled = !state.pending && !openingSony,
                modifier = Modifier.semantics {
                    contentDescription = dseeName
                }
            )
        }
    }
}

@Composable
private fun ModeControls(
    state: ProbeState,
    openingSony: Boolean,
    onMode: (AmbientMode) -> Unit,
    onApplyAmbient: (AmbientSettings, AmbientSettings) -> Unit
) {
    val ready = state.status == ControlStatus.READY
    val enabled = ready && !state.pending && !state.settingsPending && !openingSony
    val colors = MaterialTheme.colorScheme
    StudioCard {
        Text(
            stringResource(R.string.studio_sound_title),
            style = MaterialTheme.typography.titleLarge
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Row(
                Modifier.fillMaxWidth().selectableGroup().padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AmbientMode.entries.forEach { mode ->
                    ModeSegment(
                        mode,
                        ready && state.mode == mode,
                        enabled,
                        onMode,
                        Modifier.weight(1f)
                    )
                }
            }
        }
        if (ready && state.mode == AmbientMode.AMBIENT_SOUND) {
            val confirmed = state.ambientSettings
            if (confirmed != null) {
                AmbientControls(
                    confirmed,
                    enabled,
                    onApplyAmbient,
                    settingsIssue = state.settingsIssue
                )
            } else {
                Text(stringResource(R.string.headphone_settings_not_read))
            }
        }
        if (state.settingsIssue != null) SettingsFeedback(state)
    }
}

@Composable
private fun ModeSegment(
    mode: AmbientMode,
    selected: Boolean,
    enabled: Boolean,
    onMode: (AmbientMode) -> Unit,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(15.dp),
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = when {
            selected -> colors.onPrimaryContainer
            enabled -> colors.onSurface
            else -> colors.onSurfaceVariant
        }
    ) {
        Box(
            Modifier.selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { if (!selected) onMode(mode) }
            ).heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(mode.icon()),
                contentDescription = stringResource(mode.label()),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun TileCard(
    title: Int,
    description: Int,
    action: Int,
    enabled: Boolean,
    onAdd: () -> Unit
) {
    StudioCard {
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(description))
        Button(onClick = onAdd, enabled = enabled) { Text(stringResource(action)) }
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

@Composable
private fun PowerOffButton(state: ProbeState, openingSony: Boolean, onPowerOff: () -> Unit) {
    if (state.status != ControlStatus.READY || !state.headphoneStatus.canPowerOff) return
    var confirm by rememberSaveable(state.selection.target?.address) { mutableStateOf(false) }
    val enabled = !openingSony && !state.pending
    TextButton(onClick = { confirm = true }, enabled = enabled) {
        Text(stringResource(R.string.power_off_headphones))
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.power_off_headphones)) },
            text = { Text(stringResource(R.string.power_off_headphones_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = false
                        onPowerOff()
                    },
                    enabled = enabled
                ) { Text(stringResource(R.string.power_off_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}
