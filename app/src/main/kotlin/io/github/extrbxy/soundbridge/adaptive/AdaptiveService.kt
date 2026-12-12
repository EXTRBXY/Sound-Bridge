package io.github.extrbxy.soundbridge.adaptive

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.SoundBridgeApplication
import io.github.extrbxy.soundbridge.device.ControlStatus
import io.github.extrbxy.soundbridge.device.Pause
import io.github.extrbxy.soundbridge.ui.ProbeActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AdaptiveService : Service() {
    private val app get() = application as SoundBridgeApplication
    private val scope = MainScope()
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != START || !canNotify(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY

        val state = app.controller.state.value
        val target = state.selection.target
        val adaptive = app.adaptive
        val withLocation = adaptive.places.config.enabled
        if (target == null || state.selection.pause != Pause.NONE ||
            state.status != ControlStatus.READY || app.accessIssue() != null ||
            (withLocation && !canReadLocation()) ||
            (!withLocation && (!adaptive.motion.enabled || !MotionRuntime.hasPermission(this)))
        ) {
            stopSelf()
            return START_NOT_STICKY
        }

        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
            (if (withLocation) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(), type)
        } catch (_: IllegalStateException) {
            stopSelf()
            return START_NOT_STICKY
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }
        // This is a lease on the open session, not a settings/telemetry screen.
        if (!app.controller.setAdaptiveSessionLease(this, true)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        started = true
        adaptive.setBackground(true, withLocation)
        scope.launch {
            app.controller.state.collect { current ->
                if (current.selection.target != target || current.selection.pause != Pause.NONE ||
                    current.status != ControlStatus.READY || !canNotify(this@AdaptiveService)
                ) {
                    stopSelf()
                }
            }
        }
        scope.launch {
            while (isActive) {
                val placesEnabled = adaptive.places.config.enabled
                val motionEnabled =
                    adaptive.motion.enabled && MotionRuntime.hasPermission(this@AdaptiveService)
                if ((!placesEnabled && !motionEnabled) ||
                    (
                        placesEnabled &&
                            (
                                !withLocation || !PlaceLocations.hasPrecisePermission(
                                    this@AdaptiveService
                                )
                                )
                        ) ||
                    !canNotify(this@AdaptiveService)
                ) {
                    stopSelf()
                    break
                }
                delay(3_000)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (started) {
            app.adaptive.setBackground(false)
            app.controller.setAdaptiveSessionLease(this, false)
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        super.onDestroy()
    }

    private fun canReadLocation(): Boolean = PlaceLocations.hasPrecisePermission(this) &&
        getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                getString(R.string.adaptive_background_title),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val intentFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, ProbeActivity::class.java),
            intentFlags
        )
        val stop = PendingIntent.getService(this, 1, intent(this, STOP), intentFlags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_studio_headphones)
            .setContentTitle(getString(R.string.adaptive_background_title))
            .setContentText(getString(R.string.adaptive_background_notification))
            .setContentIntent(open)
            .setDeleteIntent(stop)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.adaptive_background_stop),
                    stop
                ).build()
            )
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .build()
    }

    internal companion object {
        private const val CHANNEL = "adaptive_session"
        private const val NOTIFICATION = 604
        const val START = "io.github.extrbxy.soundbridge.START_ADAPTIVE"
        private const val STOP = "io.github.extrbxy.soundbridge.STOP_ADAPTIVE"

        fun intent(context: Context, action: String? = null): Intent =
            Intent(context, AdaptiveService::class.java).setAction(action)

        fun canNotify(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance !=
                NotificationManager.IMPORTANCE_NONE
        }
    }
}
