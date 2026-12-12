package io.github.extrbxy.soundbridge.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import io.github.extrbxy.soundbridge.BuildConfig
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.SoundBridgeApplication
import io.github.extrbxy.soundbridge.adaptive.AdaptiveService
import io.github.extrbxy.soundbridge.adaptive.MotionRuntime
import io.github.extrbxy.soundbridge.adaptive.PlaceLocations
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.DeviceTarget
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.device.ProbeIssue
import io.github.extrbxy.soundbridge.tile.AmbientTileService
import io.github.extrbxy.soundbridge.tile.ModePickerTileService
import io.github.extrbxy.soundbridge.tile.SoundBridgeTileService
import io.github.extrbxy.soundbridge.update.AppUpdates
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProbeActivity : ComponentActivity() {
    private val app get() = application as SoundBridgeApplication
    private val controller get() = app.controller
    private var openingSony by mutableStateOf(false)
    private var pairedDevices by mutableStateOf<List<DeviceTarget>?>(null)
    private var requestingTile by mutableStateOf(false)
    private var pendingInstallName: String? = null
    private var pendingLocationAction: (() -> Unit)? = null
    private val adaptive get() = app.adaptive
    private val places get() = adaptive.places
    private val motion get() = adaptive.motion
    private val requestAdaptiveNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            lifecycleScope.launch { lifecycle.withResumed { startAdaptiveBackground() } }
        } else {
            message(R.string.adaptive_background_permission)
        }
    }
    private val requestMotionPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && MotionRuntime.hasPermission(this)) {
            lifecycleScope.launch { lifecycle.withResumed { motion.configureEnabled(true) } }
        } else {
            message(R.string.adaptive_motion_permission)
        }
    }
    private val requestPlacePermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val action = pendingLocationAction
        pendingLocationAction = null
        if (action != null && PlaceLocations.hasPrecisePermission(this)) {
            lifecycleScope.launch { lifecycle.withResumed { action() } }
        } else {
            message(R.string.adaptive_places_precise_required)
        }
    }
    private val requestInstallAccess = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val name = pendingInstallName
        pendingInstallName = null
        if (name != null) {
            if (packageManager.canRequestPackageInstalls()) {
                openInstaller(File(cacheDir, "updates/$name"))
            } else {
                message(R.string.update_permission_denied)
            }
        }
    }
    private val requestBluetoothPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        controller.refreshAccess()
        when (app.accessIssue()) {
            ProbeIssue.PERMISSION -> message(R.string.need_permission)
            ProbeIssue.BLUETOOTH_OFF -> showPairingSettings(R.string.bluetooth_off)
            else -> showPairedDevices()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingInstallName = savedInstanceState?.getString("pending_install_name")
        enableEdgeToEdge()
        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            SoundBridgeScreen(
                state = state,
                pairedDevices = pairedDevices,
                openingSony = openingSony,
                requestingTile = requestingTile,
                studioLayout = app.studioLayout.layout,
                onLayout = app.studioLayout::save,
                onChooseDevice = ::chooseDevice,
                onDismissDevices = { pairedDevices = null },
                onSelectDevice = { target ->
                    pairedDevices = null
                    controller.select(target)
                },
                onConnect = controller::resume,
                onDisconnect = controller::disconnect,
                onMode = controller::changeMode,
                onAddCycleTile = {
                    addTile(AmbientTileService::class.java, R.string.tile_label)
                },
                onAddPickerTile = {
                    addTile(ModePickerTileService::class.java, R.string.mode_picker_tile_label)
                },
                onOpenSony = ::handOffToSony,
                onOpenSonyGuide = ::openSonyGuide,
                onPressureVisible = { visible, record ->
                    controller.setSoundPressureVisible(this, visible, record)
                },
                onReadPressure = { controller.requestSoundPressure(this) },
                onLoadSettings = controller::loadSettings,
                onDsee = controller::setDsee,
                onControlChanged = controller::setControl,
                onMediaAction = controller::controlMedia,
                onVolume = controller::setVolume,
                onLinkChange = controller::changeLinkSetting,
                onPlaybackSource = controller::switchSource,
                onConnectPeer = controller::connectPeer,
                onPairingMode = controller::startClassicPairing,
                onOpenBluetooth = ::openBluetoothSettings,
                onOpenSoundSettings = ::openSoundSettings,
                onListening = controller::changeListening,
                onSafeListening = controller::changeSafeListening,
                onPowerOff = controller::powerOffHeadphones,
                onControlsVisible = { controller.setHeadphoneControlsVisible(this, it) },
                onApplyAmbient = controller::setAmbientSettings,
                onApplyPreset = controller::setEqualizerPreset,
                onApplyBands = controller::setEqualizerBands,
                placesSection = { AdaptivePlacesCard(places, ::withPreciseLocation) },
                motionSection = { AdaptiveMotionCard(motion, ::setMotionEnabled) },
                backgroundSection = {
                    AdaptiveBackgroundCard(
                        adaptive.runningInBackground,
                        state.status == ControlStatus.READY &&
                            (places.config.enabled || (motion.enabled && motion.permitted)),
                        state.status == ControlStatus.READY,
                        ::startAdaptiveBackground,
                        { stopService(AdaptiveService.intent(this)) }
                    )
                },
                pressureJournalSection = {
                    PressureJournalCard(
                        app.pressureJournal,
                        StudioTile.PRESSURE in app.studioLayout.layout.visible
                    )
                },
                versionSection = { showDetails, showPrompt ->
                    if (BuildConfig.DEBUG) {
                        if (showDetails) {
                            StudioCard {
                                StudioHeading(R.string.studio_layout_updates)
                                VersionLabel()
                            }
                        }
                    } else {
                        val update by app.updates.state.collectAsStateWithLifecycle()
                        UpdateSection(
                            state = update,
                            showDetails = showDetails,
                            allowPrompt = showPrompt && pairedDevices == null,
                            onCheck = { app.updates.check(manual = true) },
                            onDismiss = app.updates::dismissPrompt,
                            onInstall = app.updates::prepareInstall
                        )
                    }
                }
            )
        }
        if (!BuildConfig.DEBUG) observeUpdates()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_install_name", pendingInstallName)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        controller.setSurfaceVisible(this, true, showHeadphoneStatus = true)
    }

    override fun onResume() {
        super.onResume()
        controller.refreshAccess()
        adaptive.setScreenVisible(true)
        app.pressureJournal.refresh()
    }

    override fun onPause() {
        adaptive.setScreenVisible(false)
        app.pressureJournal.flush()
        super.onPause()
    }

    private fun startAdaptiveBackground() {
        if (adaptive.runningInBackground ||
            controller.state.value.status != ControlStatus.READY ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestAdaptiveNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        if (!AdaptiveService.canNotify(this)) {
            message(R.string.adaptive_background_permission)
            return
        }
        if (places.config.enabled && !PlaceLocations.hasPrecisePermission(this)) {
            message(R.string.adaptive_places_precise_required)
            return
        }
        try {
            startForegroundService(AdaptiveService.intent(this, AdaptiveService.START))
        } catch (_: IllegalStateException) {
            message(R.string.adaptive_background_failed)
        } catch (_: SecurityException) {
            message(R.string.adaptive_background_failed)
        }
    }

    private fun setMotionEnabled(enabled: Boolean) {
        if (enabled && !MotionRuntime.hasPermission(this)) {
            requestMotionPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            motion.configureEnabled(enabled)
        }
    }

    private fun withPreciseLocation(action: () -> Unit) {
        if (PlaceLocations.hasPrecisePermission(this)) {
            action()
        } else if (pendingLocationAction == null) {
            pendingLocationAction = action
            requestPlacePermission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    override fun onStop() {
        controller.setSurfaceVisible(this, false)
        super.onStop()
    }

    private fun observeUpdates() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    while (isActive) {
                        app.updates.check()
                        delay(AppUpdates.POLL_INTERVAL_MS)
                    }
                }
                app.updates.state.collect { state ->
                    val file = state.installRequest ?: return@collect
                    app.updates.consumeInstallRequest()
                    requestInstallation(file)
                }
            }
        }
    }

    // The release manifest declares REQUEST_INSTALL_PACKAGES and debug never calls this method.
    @SuppressLint("MissingPermission")
    private fun requestInstallation(file: File) {
        if (packageManager.canRequestPackageInstalls()) {
            openInstaller(file)
            return
        }
        pendingInstallName = file.name
        try {
            requestInstallAccess.launch(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.fromParts("package", packageName, null)
                )
            )
        } catch (_: ActivityNotFoundException) {
            pendingInstallName = null
            message(R.string.update_install_failed)
        } catch (_: SecurityException) {
            pendingInstallName = null
            message(R.string.update_install_failed)
        }
    }

    private fun openInstaller(file: File) {
        if (!file.isFile) {
            message(R.string.update_install_failed)
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
        try {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW
                ).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply { clipData = ClipData.newRawUri("APK", uri) }
            )
        } catch (_: ActivityNotFoundException) {
            message(R.string.update_install_failed)
        } catch (_: SecurityException) {
            message(R.string.update_install_failed)
        }
    }

    private fun chooseDevice() {
        when (app.accessIssue()) {
            ProbeIssue.PERMISSION -> requestBluetoothPermission.launch(
                Manifest.permission.BLUETOOTH_CONNECT
            )

            ProbeIssue.BLUETOOTH_OFF -> showPairingSettings(R.string.bluetooth_off)

            else -> showPairedDevices()
        }
    }

    private fun showPairedDevices() {
        val devices = app.pairedDevices()
        if (devices.isEmpty()) {
            showPairingSettings(R.string.no_paired_devices)
            return
        }
        pairedDevices = devices
    }

    private fun showPairingSettings(reason: Int) {
        AlertDialog.Builder(this).setMessage(reason)
            .setPositiveButton(R.string.bluetooth_settings) { _, _ -> openBluetoothSettings() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            message(R.string.bluetooth_open_failed)
        }
    }

    private fun openSonyGuide(guide: SonyGuide) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(guide.url)))
        } catch (_: ActivityNotFoundException) {
            message(R.string.maintenance_browser_unavailable)
        }
    }

    private fun openSoundSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            // Some Android variants expose spatial options only under the paired device.
            openBluetoothSettings()
        }
    }

    private fun addTile(service: Class<out SoundBridgeTileService>, label: Int) {
        if (requestingTile) return
        val manualMessage = getString(R.string.manual_tile, getText(label))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            AlertDialog.Builder(this).setMessage(manualMessage)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val manager = getSystemService(StatusBarManager::class.java)
        if (manager == null) {
            Toast.makeText(this, manualMessage, Toast.LENGTH_LONG).show()
            return
        }
        requestingTile = true
        manager.requestAddTileService(
            ComponentName(this, service),
            getText(label),
            Icon.createWithResource(this, R.drawable.ic_soundbridge),
            mainExecutor
        ) { result ->
            requestingTile = false
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> message(R.string.tile_added)

                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> message(
                    R.string.tile_exists
                )

                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit

                else -> Toast.makeText(this, manualMessage, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun handOffToSony() {
        val intent = packageManager.getLaunchIntentForPackage("com.sony.songpal.mdr")
        if (intent == null) {
            message(R.string.sony_missing)
            return
        }
        if (openingSony) return
        openingSony = true
        lifecycleScope.launch {
            try {
                controller.handOff()
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                controller.resume()
                message(R.string.sony_missing)
            } finally {
                openingSony = false
            }
        }
    }

    private fun message(resource: Int) = Toast.makeText(this, resource, Toast.LENGTH_LONG).show()
}
