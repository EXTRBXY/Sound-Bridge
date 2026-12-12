package io.github.extrbxy.soundbridge.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.DeviceTarget
import java.io.Closeable

@Composable
internal fun LeAudioStatusCard(
    target: DeviceTarget?,
    onOpenBluetooth: () -> Unit,
    onOpenGuide: (SonyGuide) -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        StudioStatusCard(R.string.le_audio_phone_title, R.string.studio_android_unsupported)
        return
    }
    if (target == null) {
        StudioStatusCard(R.string.le_audio_phone_title, R.string.no_device)
        return
    }
    val context = LocalContext.current.applicationContext
    var state by remember(target.address) { mutableStateOf<LeAudioObservation?>(null) }
    LifecycleResumeEffect(target.address, context) {
        val monitor = LeAudioMonitor(context, target.address) { state = it }
        monitor.start()
        onPauseOrDispose {
            monitor.close()
            state = null
        }
    }
    val observed = state
    if (observed == null) {
        StudioStatusCard(R.string.le_audio_phone_title, R.string.studio_status_no_data)
        return
    }
    val label = when (observed.link) {
        LeAudioLink.CONNECTED -> R.string.le_audio_connected
        LeAudioLink.CONNECTING -> R.string.le_audio_connecting
        LeAudioLink.NOT_CONFIRMED -> R.string.le_audio_not_confirmed
        null -> null
    }
    StudioCard {
        StudioHeading(R.string.le_audio_phone_title)
        when (observed.supported) {
            true -> Text(stringResource(R.string.le_audio_phone_supported))
            false -> Text(stringResource(R.string.le_audio_phone_unsupported))
            null -> Unit
        }
        if (label != null) {
            Text(stringResource(label))
        } else if (observed.supported == true) {
            Text(stringResource(R.string.le_audio_profile_unknown))
        }
        if (observed.supported == true && observed.link != LeAudioLink.CONNECTED) {
            Text(
                stringResource(R.string.le_audio_setup_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { onOpenGuide(SonyGuide.LE_AUDIO) }) {
                Text(stringResource(R.string.le_audio_setup_guide))
            }
        }
        if (observed.supported != false) {
            TextButton(onClick = onOpenBluetooth) {
                Text(stringResource(R.string.bluetooth_settings))
            }
        }
    }
}

private data class LeAudioObservation(val supported: Boolean?, val link: LeAudioLink?)

private enum class LeAudioLink { CONNECTED, CONNECTING, NOT_CONFIRMED }

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class LeAudioMonitor(
    private val context: Context,
    private val address: String,
    private val onState: (LeAudioObservation?) -> Unit
) : BluetoothProfile.ServiceListener,
    Closeable {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var profile: BluetoothProfile? = null
    private var serviceAvailable = false
    private var wasEnabled = false
    private var proxyRequested = false
    private var registered = false
    private var closed = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Never use an intent's extras as evidence of the selected headset's state.
            update()
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (!canRead() || adapter == null || !BluetoothAdapter.checkBluetoothAddress(address)) {
            return
        }
        try {
            val filter = IntentFilter(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            // Bluetooth broadcasts may originate from the platform's privileged Bluetooth app.
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            registered = true
            update()
        } catch (_: SecurityException) {
            close()
        }
    }

    override fun onServiceConnected(profileId: Int, proxy: BluetoothProfile) {
        if (profileId != BluetoothProfile.LE_AUDIO) return
        if (closed) {
            closeProxy(proxy)
            return
        }
        profile = proxy
        serviceAvailable = true
        update()
    }

    override fun onServiceDisconnected(profileId: Int) {
        if (profileId == BluetoothProfile.LE_AUDIO) {
            serviceAvailable = false
            update()
        }
    }

    @SuppressLint("MissingPermission")
    private fun update() {
        if (closed) return
        val bluetooth = adapter
        if (!canRead() || bluetooth == null) {
            onState(null)
            return
        }
        val state = try {
            if (!bluetooth.isEnabled) {
                wasEnabled = false
                null
            } else {
                val justEnabled = !wasEnabled
                wasEnabled = true
                val support = when (bluetooth.isLeAudioSupported) {
                    BluetoothStatusCodes.FEATURE_SUPPORTED -> true
                    BluetoothStatusCodes.FEATURE_NOT_SUPPORTED -> false
                    else -> null
                }
                if (justEnabled && !proxyRequested && support != false) {
                    proxyRequested =
                        bluetooth.getProfileProxy(context, this, BluetoothProfile.LE_AUDIO)
                }
                val connection = profile?.takeIf { serviceAvailable && support != false }?.let {
                    when (it.getConnectionState(bluetooth.getRemoteDevice(address))) {
                        BluetoothProfile.STATE_CONNECTED -> LeAudioLink.CONNECTED

                        BluetoothProfile.STATE_CONNECTING -> LeAudioLink.CONNECTING

                        // A separately paired LE identity may not match the saved Classic address.
                        else -> LeAudioLink.NOT_CONFIRMED
                    }
                }
                if (support == null && connection == null) {
                    null
                } else {
                    LeAudioObservation(
                        supported = support ?: true.takeIf { connection == LeAudioLink.CONNECTED },
                        link = connection
                    )
                }
            }
        } catch (_: SecurityException) {
            null
        }
        onState(state)
    }

    override fun close() {
        if (closed) return
        closed = true
        if (registered) context.unregisterReceiver(receiver)
        profile?.let(::closeProxy)
        profile = null
    }

    private fun closeProxy(proxy: BluetoothProfile) {
        try {
            adapter?.closeProfileProxy(BluetoothProfile.LE_AUDIO, proxy)
        } catch (_: SecurityException) {
            // Access may have been revoked since obtaining the profile.
        }
    }

    private fun canRead(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
}
