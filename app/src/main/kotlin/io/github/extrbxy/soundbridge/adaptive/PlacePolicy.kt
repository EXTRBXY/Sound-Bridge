package io.github.extrbxy.soundbridge.adaptive

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSettings
import io.github.extrbxy.soundbridge.device.validAsPreset
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal data class PlacePoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
    }

    fun distanceTo(other: PlacePoint): Double {
        val lat1 = Math.toRadians(latitude)
        val lat2 = Math.toRadians(other.latitude)
        val dLon = Math.toRadians(other.longitude - longitude)
        val a = sin((lat2 - lat1) / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_000.0
    }
}

internal data class PlaceRule(
    val id: String,
    val center: PlacePoint,
    val radiusMeters: Int,
    val mode: AmbientMode,
    val transparency: AmbientSettings? = null
) {
    init {
        require(id.isNotBlank() && radiusMeters in 100..1_000)
        require(
            transparency == null ||
                (mode == AmbientMode.AMBIENT_SOUND && transparency.validAsPreset())
        )
    }
}

internal data class PlaceFix(
    val point: PlacePoint,
    val accuracyMeters: Float,
    val monotonicMillis: Long
)

internal data class PlaceDecision(
    val placeId: String?,
    val mode: AmbientMode?,
    val transparency: AmbientSettings? = null
)

/**
 * Pure policy: two distinct trustworthy fixes for a transition, an exit margin, no arbitrary
 * winner at overlapping places. Never actuates hardware and never persists a fix.
 */
internal class PlacePolicy(
    private val places: List<PlaceRule>,
    private val outsideMode: AmbientMode? = null
) {
    init {
        require(places.map { it.id }.distinct().size == places.size)
    }

    private var initialized = false
    private var currentId: String? = null
    private var lastTimestamp = -1L
    private var proposal: Proposal? = null
    private var latestUnambiguousDecision: PlaceDecision? = null

    fun stillSupports(decision: PlaceDecision, nowMillis: Long): Boolean =
        latestUnambiguousDecision == decision &&
            nowMillis - lastTimestamp in 0..MAX_AGE_MILLIS

    fun allowsMotion(nowMillis: Long): Boolean =
        initialized && currentId == null && outsideMode == null &&
            stillSupports(PlaceDecision(null, null), nowMillis)

    fun observe(fix: PlaceFix, nowMillis: Long): PlaceDecision? {
        if (fix.monotonicMillis < 0 || fix.monotonicMillis > nowMillis ||
            nowMillis - fix.monotonicMillis > MAX_AGE_MILLIS ||
            fix.monotonicMillis <= lastTimestamp
        ) {
            return null
        }
        lastTimestamp = fix.monotonicMillis
        if (!fix.accuracyMeters.isFinite() || fix.accuracyMeters !in 0f..MAX_ACCURACY_METERS) {
            proposal = null
            latestUnambiguousDecision = null
            return null
        }
        val candidates = places.map { it to fix.point.distanceTo(it.center) }
        val inside = candidates.filter { (place, distance) ->
            distance + fix.accuracyMeters <= place.radiusMeters
        }.singleOrNull()?.first?.takeIf { candidate ->
            candidates.none { (other, distance) ->
                other.id != candidate.id && distance - fix.accuracyMeters <= other.radiusMeters
            }
        }
        val outside = candidates.all { (place, distance) ->
            distance - fix.accuracyMeters >= place.radiusMeters + EXIT_MARGIN_METERS
        }
        val next = when {
            inside != null -> PlaceDecision(inside.id, inside.mode, inside.transparency)
            outside -> PlaceDecision(null, outsideMode)
            else -> null
        }
        latestUnambiguousDecision = next
        if (next == null || (initialized && next.placeId == currentId)) {
            proposal = null
            return null
        }
        val previous = proposal
        if (previous?.decision != next || fix.monotonicMillis - previous.since > MAX_AGE_MILLIS) {
            proposal = Proposal(next, fix.monotonicMillis)
            return null
        }
        if (fix.monotonicMillis - previous.since < STABILITY_MILLIS) return null
        proposal = null
        initialized = true
        currentId = next.placeId
        return next
    }

    private data class Proposal(val decision: PlaceDecision, val since: Long)

    private companion object {
        const val MAX_AGE_MILLIS = 30_000L
        const val MAX_ACCURACY_METERS = 100f
        const val EXIT_MARGIN_METERS = 35
        const val STABILITY_MILLIS = 3_000L
    }
}
