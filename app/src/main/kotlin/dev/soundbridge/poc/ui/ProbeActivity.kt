package dev.soundbridge.poc.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.soundbridge.poc.R
import dev.soundbridge.poc.SoundBridgeApplication
import dev.soundbridge.poc.device.AmbientMode
import dev.soundbridge.poc.device.ControlStatus
import dev.soundbridge.poc.device.Pause
import dev.soundbridge.poc.device.ProbeIssue
import dev.soundbridge.poc.device.ProbeState
import dev.soundbridge.poc.tile.AmbientTileService
import dev.soundbridge.poc.tile.ModePickerTileService
import dev.soundbridge.poc.tile.SoundBridgeTileService
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ProbeActivity : Activity() {
    private val app get() = application as SoundBridgeApplication
    private val controller get() = app.controller
    private val scope = MainScope()
    private var observing: Job? = null
    private var openingSony = false

    private lateinit var content: LinearLayout
    private lateinit var device: TextView
    private lateinit var status: TextView
    private lateinit var mode: TextView
    private lateinit var timing: TextView
    private lateinit var select: Button
    private lateinit var connect: Button
    private lateinit var disconnect: Button
    private lateinit var sony: Button
    private lateinit var modeButtons: List<Button>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).also { it.orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(content) }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            val padding = (20 * resources.displayMetrics.density).roundToInt()
            content.setPadding(
                bars.left + padding,
                bars.top + padding,
                bars.right + padding,
                bars.bottom + padding
            )
            insets
        }
        setContentView(scroll)
        text(24).setText(R.string.app_name)
        device = text(18)
        status = text(16)
        mode = text(18)
        timing = text(14)
        select = button(R.string.select_device, ::chooseDevice)
        connect = button(R.string.connect_device) { controller.resume() }
        disconnect = button(R.string.disconnect_device) { controller.disconnect() }
        modeButtons = AmbientMode.entries.map { desired ->
            button(desired.label()) { controller.changeMode(desired) }
        }
        button(R.string.add_tile) {
            addTile(AmbientTileService::class.java, R.string.tile_label)
        }
        button(R.string.add_mode_picker_tile) {
            addTile(ModePickerTileService::class.java, R.string.mode_picker_tile_label)
        }
        sony = button(R.string.open_sony, ::handOffToSony)
        render(controller.state.value)
    }

    override fun onStart() {
        super.onStart()
        controller.setScreenVisible(true)
        observing = scope.launch { controller.state.collect(::render) }
    }

    override fun onResume() {
        super.onResume()
        controller.refreshAccess()
    }

    override fun onStop() {
        observing?.cancel()
        controller.setScreenVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render(state: ProbeState) {
        device.text = state.selection.target?.label ?: getString(R.string.no_device)
        status.setText(state.statusLabel())
        mode.setText(state.mode.label())
        timing.text =
            state.lastSwitchMillis?.let { getString(R.string.switch_timing, it) }.orEmpty()
        select.isEnabled = !openingSony
        connect.isEnabled = !openingSony && state.selection.target != null &&
            state.status != ControlStatus.CONNECTING && state.status != ControlStatus.READY
        connect.setText(
            if (state.selection.pause ==
                Pause.SONY_HANDOFF
            ) {
                R.string.return_control
            } else {
                R.string.connect_device
            }
        )
        disconnect.isEnabled =
            state.status == ControlStatus.CONNECTING || state.status == ControlStatus.READY
        sony.isEnabled = !openingSony && state.selection.pause != Pause.SONY_HANDOFF
        modeButtons.forEach { it.isEnabled = state.status == ControlStatus.READY && !state.pending }
    }

    private fun chooseDevice() {
        when (app.accessIssue()) {
            ProbeIssue.PERMISSION -> requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                REQUEST_DEVICE
            )

            ProbeIssue.BLUETOOTH_OFF -> showPairingSettings(R.string.bluetooth_off)

            else -> showPairedDevices()
        }
    }

    override fun onRequestPermissionsResult(
        code: Int,
        permissions: Array<out String>,
        results: IntArray
    ) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != REQUEST_DEVICE) return
        controller.refreshAccess()
        when (app.accessIssue()) {
            ProbeIssue.PERMISSION -> message(R.string.need_permission)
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
        val labels = devices.map {
            getString(R.string.paired_device_label, it.label, it.address.takeLast(5))
        }
        AlertDialog.Builder(this).setTitle(R.string.select_device)
            .setItems(labels.toTypedArray()) { _, index -> controller.select(devices[index]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
        manager.requestAddTileService(
            ComponentName(this, service),
            getText(label),
            Icon.createWithResource(this, R.drawable.ic_soundbridge),
            mainExecutor
        ) { result ->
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
        render(controller.state.value)
        scope.launch {
            try {
                controller.handOff()
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                controller.resume()
                message(R.string.sony_missing)
            } finally {
                openingSony = false
                render(controller.state.value)
            }
        }
    }

    private fun text(size: Int) = TextView(this).also {
        it.textSize = size.toFloat()
        content.addView(it)
    }

    private fun button(label: Int, clicked: () -> Unit) = Button(this).also {
        it.setText(label)
        it.setOnClickListener { clicked() }
        content.addView(it, LinearLayout.LayoutParams(-1, -2))
    }

    private fun message(resource: Int) = Toast.makeText(this, resource, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_DEVICE = 1
    }
}
