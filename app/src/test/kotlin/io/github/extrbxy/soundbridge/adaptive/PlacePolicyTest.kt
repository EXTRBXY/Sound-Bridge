package io.github.extrbxy.soundbridge.adaptive

import io.github.extrbxy.soundbridge.device.AmbientMode
import io.github.extrbxy.soundbridge.device.AmbientSensitivity
import io.github.extrbxy.soundbridge.device.AmbientSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacePolicyTest {
    private val station = PlacePoint(0.0, 0.0)
    private val uncertainBoundary = PlacePoint(0.0, 0.001)
    private val outside = PlacePoint(0.0, 0.005)
    private val transparency = AmbientMode.AMBIENT_SOUND
    private val headsetOff = AmbientMode.OFF
    private val place = PlaceRule("station", station, 150, transparency)

    @Test
    fun `mode changes only on stable entry and confirmed exit`() {
        val policy = PlacePolicy(listOf(place), headsetOff)
        assertNull(policy.observe(fix(station, 1_000), 1_000))
        assertNull(policy.observe(fix(station, 3_000), 3_000))
        assertEquals(
            PlaceDecision("station", transparency),
            policy.observe(fix(station, 4_000), 4_000)
        )
        assertNull(policy.observe(fix(station, 7_000), 7_000))
        assertNull(policy.observe(fix(uncertainBoundary, 8_000, 55f), 8_000))
        assertNull(policy.observe(fix(outside, 10_000), 10_000))
        assertEquals(PlaceDecision(null, headsetOff), policy.observe(fix(outside, 13_000), 13_000))
        assertNull(policy.observe(fix(outside, 20_000), 20_000))
    }

    @Test
    fun `no auto command for stale fixes or ambiguous overlap`() {
        val other = place.copy(id = "shop", mode = headsetOff)
        val policy = PlacePolicy(listOf(place, other))
        assertNull(policy.observe(fix(station, 500), 50_000))
        assertNull(policy.observe(fix(station, 51_000), 51_000))
        assertNull(policy.observe(fix(station, 54_000), 54_000))
        assertNull(policy.observe(fix(outside, 58_000, 200f), 58_000))
        assertNull(policy.observe(fix(outside, 59_000), 59_000))
        assertNull(policy.observe(fix(outside, 59_000), 62_000))
        assertEquals(PlaceDecision(null, null), policy.observe(fix(outside, 62_000), 62_000))
    }

    @Test
    fun `queued change requires recent unambiguous location even after stable entry`() {
        val maybeOtherPlace = PlaceRule("shop", PlacePoint(0.0, 0.0015), 150, headsetOff)
        val policy = PlacePolicy(listOf(place, maybeOtherPlace))
        val decision = PlaceDecision("station", transparency)
        assertNull(policy.observe(fix(station, 1_000), 1_000))
        assertEquals(decision, policy.observe(fix(station, 4_000), 4_000))
        assertTrue(policy.stillSupports(decision, 5_000))
        assertFalse(policy.stillSupports(decision, 35_000))

        // The point is well inside the station, but the error radius intersects the shop.
        assertNull(policy.observe(fix(station, 6_000, 30f), 6_000))
        assertFalse(policy.stillSupports(decision, 6_000))
        assertNull(policy.observe(fix(station, 8_000), 8_000))
        assertTrue(policy.stillSupports(decision, 9_000))
        assertNull(policy.observe(fix(outside, 10_000), 10_000))
        assertFalse(policy.stillSupports(decision, 10_000))
    }

    @Test
    fun `motion is allowed only after a recent confirmed exit without an outside preset`() {
        val noOutsideMode = PlacePolicy(listOf(place))
        val fixedOutsideMode = PlacePolicy(listOf(place), headsetOff)
        for (policy in listOf(noOutsideMode, fixedOutsideMode)) {
            assertFalse(policy.allowsMotion(1_000))
            policy.observe(fix(outside, 2_000), 2_000)
            assertFalse(policy.allowsMotion(2_000))
            policy.observe(fix(outside, 5_000), 5_000)
        }
        assertFalse(fixedOutsideMode.allowsMotion(5_000))
        assertTrue(noOutsideMode.allowsMotion(5_000))
        assertFalse(noOutsideMode.allowsMotion(36_000))
        noOutsideMode.observe(fix(station, 7_000), 7_000)
        assertFalse(noOutsideMode.allowsMotion(7_000))
    }

    @Test
    fun `distance works on opposite sides of the date line`() {
        val a = PlacePoint(0.0, 179.999)
        val b = PlacePoint(0.0, -179.999)
        assertEquals(222.4, a.distanceTo(b), 1.0)
    }

    @Test
    fun `editing a saved place is local and preserves its anchor`() {
        val other = place.copy(id = "shop")
        val initial =
            PlacePreferences(true, listOf(SavedPlace("Station", place), SavedPlace("Shop", other)))
        val settings = AmbientSettings(15, true, false, AmbientSensitivity.STANDARD)
        val edited = initial.editRule(place.id, " Office ", 250, transparency, settings)
        val first = edited.places.first()
        assertEquals("Office", first.label)
        assertEquals(place.center, first.rule.center)
        assertEquals(place.id, first.rule.id)
        assertEquals(250, first.rule.radiusMeters)
        assertEquals(settings, first.rule.transparency)
        assertEquals(initial.places.last(), edited.places.last())

        val policy = PlacePolicy(edited.places.take(1).map(SavedPlace::rule))
        assertNull(policy.observe(fix(station, 1_000), 1_000))
        assertEquals(
            PlaceDecision(place.id, transparency, settings),
            policy.observe(fix(station, 4_000), 4_000)
        )
        assertEquals(edited, edited.editRule(place.id, "Not valid", 250, headsetOff, settings))
    }

    private fun fix(point: PlacePoint, time: Long, accuracy: Float = 12f): PlaceFix =
        PlaceFix(point, accuracy, time)
}
