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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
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
    var editing by rememberSaveable { mutableStateOf(false) }
    var additionalExpanded by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<StudioCategory?>(null) }
    val screenScroll = rememberScrollState()
    val sectionState = rememberSaveableStateHolder()
    BackHandler(enabled = editing) { editing = false }
    val category = selectedCategory?.takeIf { target ->
        studioLayout.hidden.any { it.category == target }
    }
    val hidden = if (additionalExpanded && !editing) {
        val labels = mutableMapOf<StudioTile, String>()
        for (tile in studioLayout.hidden) {
            labels[tile] = stringResource(tile.title) + " " + stringResource(tile.category.title)
        }
        matchingStudioTiles(studioLayout.hidden, category, search, labels)
    } else {
        emptyList()
    }
    val displayedSections = if (!editing) studioLayout.visible + hidden else emptyList()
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
                onDisconnect
            )

            StudioTile.AMBIENT -> ModeControls(state, openingSony, onMode, onApplyAmbient)

            StudioTile.EQUALIZER -> StudioEqualizer(
                state,
                openingSony,
                onLoadSettings,
                onApplyPreset,
                onApplyBands
            )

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

    val feedback = state.settingsIssue?.let { stringResource(it.feedbackLabel()) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(feedback) {
        if (feedback != null) snackbar.showSnackbar(feedback)
    }
    SoundBridgeTheme {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(painterResource(R.drawable.ic_soundbridge), contentDescription = null)
                        Text(
                            stringResource(
                                if (editing) R.string.studio_layout_edit else R.string.app_name
                            ),
                            modifier = Modifier.weight(1f).padding(start = 10.dp),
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
                                    contentDescription = stringResource(R.string.studio_layout_edit)
                                )
                            }
                        }
                    }
                    if (editing) {
                        StudioLayoutEditor(studioLayout, onLayout, Modifier.weight(1f))
                    } else {
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(screenScroll)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            for (tile in studioLayout.visible) {
                                key(tile) {
                                    sectionState.SaveableStateProvider(tile.stableId) {
                                        StudioSection(tile, state) { card(tile, true) }
                                    }
                                }
                            }
                            if (studioLayout.hidden.isNotEmpty()) {
                                AdditionalSectionsToggle(
                                    additionalExpanded,
                                    onToggle = { additionalExpanded = !additionalExpanded }
                                )
                                if (additionalExpanded) {
                                    StudioCatalogFilter(
                                        search,
                                        { search = it },
                                        category,
                                        { selectedCategory = it },
                                        studioLayout.hidden
                                    )
                                    if (hidden.isEmpty()) {
                                        Text(stringResource(R.string.studio_catalog_empty))
                                    }
                                    for (tile in hidden) {
                                        key(tile) {
                                            StudioSection(tile, state) { card(tile, false) }
                                        }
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
    onDisconnect: () -> Unit
) {
    val target = state.selection.target
    val connected = state.status == ControlStatus.READY
    val connecting = state.status == ControlStatus.CONNECTING
    val connectionLabel = if (connected &&
        state.pending
    ) {
        R.string.status_connected
    } else {
        state.statusLabel()
    }
    val chooseLabel = stringResource(R.string.select_device)
    StudioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                painterResource(R.drawable.ic_panel_connection),
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    target?.label ?: stringResource(R.string.no_device),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(connectionLabel),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val battery = state.headphoneStatus.battery?.takeIf { connected }
            Column(
                Modifier.widthIn(min = 60.dp),
                horizontalAlignment = Alignment.End
            ) {
                val label = when {
                    battery == null -> "—"
                    battery.charging -> stringResource(R.string.battery_charging, battery.percent)
                    else -> stringResource(R.string.battery_percent, battery.percent)
                }
                Text(
                    label,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
                )
                Text(
                    stringResource(R.string.studio_battery),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StudioBusyIndicator(
                busy = connecting || state.pending,
                description = stringResource(R.string.status_switching)
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onChooseDevice,
                enabled = !openingSony,
                modifier = Modifier.weight(1f)
            ) {
                Text(chooseLabel)
            }
            TextButton(
                onClick = if (connected || connecting) onDisconnect else onConnect,
                enabled = !openingSony && target != null,
                modifier = Modifier.weight(1f)
            ) {
                val action = when {
                    connecting -> R.string.studio_connect_cancel
                    connected -> R.string.disconnect_device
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
        StudioHeading(R.string.headphone_details)
        Text(stringResource(R.string.headphone_codec, details.codec?.label ?: "—"))
        Text(stringResource(R.string.headphone_firmware, details.firmware ?: "—"))
        if (state.status !=
            ControlStatus.READY
        ) {
            Text(stringResource(R.string.studio_status_no_connection))
        }
        state.lastSwitchMillis?.takeIf { state.status == ControlStatus.READY }?.let {
            Text(stringResource(R.string.switch_timing, it))
        }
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
                StudioHeading(R.string.headphone_dsee)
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
    val confirmed = state.ambientSettings.takeIf {
        ready && state.mode == AmbientMode.AMBIENT_SOUND
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    StudioCard {
        StudioHeading(R.string.studio_sound_title)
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
        val modeLabel = when {
            !ready -> stringResource(R.string.studio_status_no_connection)
            state.mode == null -> stringResource(R.string.studio_status_reading)
            else -> stringResource(R.string.studio_current_mode, stringResource(state.mode.label()))
        }
        Text(
            modeLabel,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        AmbientLevelRow(confirmed, enabled, state.settingsIssue, onApplyAmbient)
        StudioDisclosure(
            R.string.studio_transparency_settings,
            expanded,
            enabled = confirmed != null || expanded,
            onClick = { expanded = !expanded }
        )
        if (expanded && confirmed != null) {
            AmbientControls(
                confirmed,
                enabled,
                onApplyAmbient,
                state.settingsIssue,
                showLevel = false
            )
        }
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
        StudioHeading(title)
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
    StudioCard {
        StudioHeading(R.string.studio_layout_power)
        TextButton(onClick = { confirm = true }, enabled = enabled) {
            Text(stringResource(R.string.power_off_headphones))
        }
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
