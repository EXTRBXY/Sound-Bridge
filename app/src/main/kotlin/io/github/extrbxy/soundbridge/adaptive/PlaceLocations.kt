package io.github.extrbxy.soundbridge.adaptive

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import java.io.Closeable

/** A foreground-only source. The UI owns its lifetime and only subscribes after explicit opt-in. */
internal class PlaceLocations(
    private val context: Context,
    private val onLocation: (PlaceFix) -> Unit
) : Closeable {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var running = false
    private val listener = LocationListener { location ->
        if (running && hasPrecisePermission(context)) location.asPlaceFix()?.let(onLocation)
    }

    @SuppressLint("MissingPermission") // Permission is checked immediately before registering.
    fun start(): Boolean {
        val service = manager ?: return false
        if (!hasPrecisePermission(context) || !service.isLocationEnabled) return false
        if (running) return true
        val preferred = listOf(
            LocationManager.FUSED_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        )
        val request = LocationRequest.Builder(4_000)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(3_000)
            .build()
        running = true
        for (provider in preferred) {
            if (!service.hasProvider(provider) || !service.isProviderEnabled(provider)) continue
            try {
                service.requestLocationUpdates(provider, request, context.mainExecutor, listener)
                return true
            } catch (_: IllegalArgumentException) {
                // A provider can disappear when device location changes.
            } catch (_: SecurityException) {
                break
            }
        }
        running = false
        return false
    }

    override fun close() {
        if (!running) return
        running = false
        try {
            manager?.removeUpdates(listener)
        } catch (_: SecurityException) {
            // Access can be revoked while the screen is visible.
        }
    }

    private fun Location.asPlaceFix(): PlaceFix? {
        if (!hasAccuracy() || !accuracy.isFinite() || latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {
            return null
        }
        return PlaceFix(
            PlacePoint(latitude, longitude),
            accuracy,
            elapsedRealtimeNanos / 1_000_000L
        )
    }

    companion object {
        fun hasPrecisePermission(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
    }
}
