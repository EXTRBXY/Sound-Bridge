package io.github.extrbxy.soundbridge

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import io.github.extrbxy.soundbridge.adaptive.AdaptiveRuntime
import io.github.extrbxy.soundbridge.device.DeviceTarget
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.device.PressureJournalStore
import io.github.extrbxy.soundbridge.device.ProbeController
import io.github.extrbxy.soundbridge.device.ProbeIssue
import io.github.extrbxy.soundbridge.device.ProbeSelection
import io.github.extrbxy.soundbridge.sony.Xm6Session
import io.github.extrbxy.soundbridge.transport.RfcommTransport
import io.github.extrbxy.soundbridge.ui.StudioLayoutStore
import io.github.extrbxy.soundbridge.update.AppUpdates
import java.io.IOException
import kotlinx.coroutines.MainScope

class SoundBridgeApplication : Application() {
    private val scope = MainScope()
    internal val adaptive by lazy {
        AdaptiveRuntime(this, scope, controller) {
            Toast.makeText(this, R.string.adaptive_places_location_unavailable, Toast.LENGTH_SHORT)
                .show()
        }
    }
    internal val studioLayout by lazy { StudioLayoutStore(this) }
    internal val pressureJournal by lazy { PressureJournalStore(this, scope) }
    internal val updates by lazy { AppUpdates(this, scope) }
    private val preferences by lazy { getSharedPreferences("probe_selection", MODE_PRIVATE) }
    private val adapter: BluetoothAdapter? get() = getSystemService(
        BluetoothManager::class.java
    )?.adapter

    lateinit var controller: ProbeController
        private set

    override fun onCreate() {
        super.onCreate()
        controller =
            ProbeController(
                scope,
                savedSelection(),
                ::saveSelection,
                ::accessIssue,
                onPressureSample = { level -> pressureJournal.observe(level) },
                open = ::openSession
            )
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = controller.refreshAccess()
        }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    fun accessIssue(): ProbeIssue? = when {
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED ->
            ProbeIssue.PERMISSION

        adapter?.isEnabled != true -> ProbeIssue.BLUETOOTH_OFF

        else -> null
    }

    // Permission may be revoked between the check and the binder call.
    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<DeviceTarget> {
        if (accessIssue() != null) return emptyList()
        return try {
            adapter?.bondedDevices.orEmpty()
                .map { DeviceTarget(it.address, it.name ?: getString(R.string.unnamed_device)) }
                .sortedWith(
                    compareByDescending<DeviceTarget> {
                        it.label.contains("WH-1000XM6", true)
                    }
                        .thenBy { it.label }
                )
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openSession(target: DeviceTarget): Xm6Session {
        when (accessIssue()) {
            ProbeIssue.PERMISSION -> throw SecurityException()
            ProbeIssue.BLUETOOTH_OFF -> throw IOException("Bluetooth disabled")
            else -> Unit
        }
        val device = adapter?.bondedDevices?.firstOrNull { it.address == target.address }
            ?: throw IOException("Selected device is no longer paired")
        return Xm6Session(RfcommTransport.connect(device, Xm6Session.SERVICE))
    }

    private fun savedSelection(): ProbeSelection {
        val address = preferences.getString("device_address", null)
        val label = preferences.getString("device_label", null)
        val target = if (address != null && label != null) DeviceTarget(address, label) else null
        val savedPause = Pause.entries.firstOrNull {
            it.name == preferences.getString("pause", null)
        }
        return ProbeSelection(target, savedPause ?: Pause.NONE)
    }

    private fun saveSelection(selection: ProbeSelection) {
        preferences.edit()
            .putString("device_address", selection.target?.address)
            .putString("device_label", selection.target?.label)
            .putString("pause", selection.pause.name)
            .apply()
    }
}
