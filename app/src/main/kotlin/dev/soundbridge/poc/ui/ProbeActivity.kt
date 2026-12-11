package dev.soundbridge.poc.ui

import android.Manifest
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.soundbridge.poc.R
import dev.soundbridge.poc.SoundBridgeApplication
import dev.soundbridge.poc.device.DeviceTarget
import dev.soundbridge.poc.device.Pause
import dev.soundbridge.poc.device.ProbeIssue
import dev.soundbridge.poc.tile.AmbientTileService
import dev.soundbridge.poc.tile.ModePickerTileService
import dev.soundbridge.poc.tile.SoundBridgeTileService
import kotlinx.coroutines.launch

class ProbeActivity : ComponentActivity() {
    private val app get() = application as SoundBridgeApplication
    private val controller get() = app.controller
    private var openingSony by mutableStateOf(false)
    private var pairedDevices by mutableStateOf<List<DeviceTarget>?>(null)
    private var requestingTile by mutableStateOf(false)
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
        enableEdgeToEdge()
        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            SoundBridgeScreen(
                state = state,
                pairedDevices = pairedDevices,
                openingSony = openingSony,
                requestingTile = requestingTile,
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
                onOpenSony = ::handOffToSony
            )
        }
    }

    override fun onStart() {
        super.onStart()
        controller.setSurfaceVisible(this, true)
    }

    override fun onResume() {
        super.onResume()
        controller.refreshAccess()
    }

    override fun onStop() {
        controller.setSurfaceVisible(this, false)
        super.onStop()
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
            .setPositiveButton(R.string.bluetooth_settings) { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    message(R.string.bluetooth_off)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
