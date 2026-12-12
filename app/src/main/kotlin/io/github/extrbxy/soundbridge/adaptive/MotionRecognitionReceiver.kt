package io.github.extrbxy.soundbridge.adaptive

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import java.io.Closeable
import java.util.UUID

/** Explicit receiver, accessible externally only via the registration's PendingIntent. */
class MotionRecognitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val subscription = active ?: return
        if (intent.action != ACTION || intent.data != subscription.address) return
        val events = try {
            ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
        } catch (_: RuntimeException) {
            return
        }
        subscription.deliver(
            events.mapNotNull { event ->
                val scene = fromGoogle[event.activityType] ?: return@mapNotNull null
                val entering = when (event.transitionType) {
                    ActivityTransition.ACTIVITY_TRANSITION_ENTER -> true
                    ActivityTransition.ACTIVITY_TRANSITION_EXIT -> false
                    else -> return@mapNotNull null
                }
                MotionTransition(scene, entering, event.elapsedRealTimeNanos)
            }
        )
    }

    private class Subscription(val address: Uri, val deliver: (List<MotionTransition>) -> Unit)

    internal companion object {
        private const val ACTION = "io.github.extrbxy.soundbridge.MOTION_TRANSITION"
        private val fromGoogle = mapOf(
            DetectedActivity.IN_VEHICLE to MotionScene.VEHICLE,
            DetectedActivity.RUNNING to MotionScene.RUNNING,
            DetectedActivity.WALKING to MotionScene.WALKING,
            DetectedActivity.STILL to MotionScene.STILL
        )
        private var active: Subscription? = null

        // MotionRuntime checks the runtime permission before registering.
        @SuppressLint("MissingPermission")
        fun subscribe(
            context: Context,
            onEvents: (List<MotionTransition>) -> Unit,
            onFailure: () -> Unit
        ): Closeable {
            val address = Uri.parse("soundbridge-motion://subscription/${UUID.randomUUID()}")
            val subscription = Subscription(address, onEvents)
            val client = ActivityRecognition.getClient(context)
            val pending = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, MotionRecognitionReceiver::class.java)
                    .setAction(ACTION)
                    .setData(address),
                // Google writes the result extras into this explicit, unexported callback.
                PendingIntent.FLAG_MUTABLE
            )
            val transitions = fromGoogle.keys.flatMap { type ->
                listOf(
                    ActivityTransition.ACTIVITY_TRANSITION_ENTER,
                    ActivityTransition.ACTIVITY_TRANSITION_EXIT
                ).map { transition ->
                    ActivityTransition.Builder()
                        .setActivityType(type)
                        .setActivityTransition(transition)
                        .build()
                }
            }
            fun remove() {
                try {
                    client.removeActivityTransitionUpdates(pending)
                } catch (_: SecurityException) {
                    // Revoked access also invalidates the subscription on this side.
                }
            }
            active = subscription
            try {
                client.requestActivityTransitionUpdates(
                    ActivityTransitionRequest(transitions),
                    pending
                )
                    .addOnSuccessListener {
                        if (active !== subscription) remove()
                    }
                    .addOnFailureListener {
                        if (active === subscription) onFailure()
                    }
            } catch (_: SecurityException) {
                if (active === subscription) active = null
                pending.cancel()
                throw SecurityException("Activity recognition permission lost")
            }
            return Closeable {
                if (active === subscription) active = null
                remove()
                pending.cancel()
            }
        }
    }
}
