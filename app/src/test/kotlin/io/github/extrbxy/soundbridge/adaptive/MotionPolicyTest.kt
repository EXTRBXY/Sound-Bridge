package io.github.extrbxy.soundbridge.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPolicyTest {
    private val policy = MotionPolicy(10_000_000_000L)

    @Test
    fun `ignores deliveries from before resume and in the future`() {
        assertFalse(
            policy.observe(
                listOf(event(MotionScene.STILL, true, 9), event(MotionScene.RUNNING, true, 50)),
                ns(12)
            )
        )
        assertNull(policy.current)
        assertTrue(policy.observe(listOf(event(MotionScene.WALKING, true, 11)), ns(12)))
        assertFalse(policy.observe(listOf(event(MotionScene.WALKING, false, 10)), ns(13)))
        assertEquals(MotionScene.WALKING, policy.current)
        assertFalse(policy.observe(listOf(event(MotionScene.STILL, true, 15)), ns(46)))
    }

    @Test
    fun `vehicle survives a temporary stop until an exit event`() {
        assertTrue(policy.observe(listOf(event(MotionScene.VEHICLE, true, 11)), ns(11)))
        assertFalse(policy.observe(listOf(event(MotionScene.STILL, true, 12)), ns(12)))
        assertEquals(MotionScene.VEHICLE, policy.current)
        assertTrue(policy.observe(listOf(event(MotionScene.VEHICLE, false, 13)), ns(13)))
        assertEquals(MotionScene.STILL, policy.current)
        assertTrue(policy.observe(listOf(event(MotionScene.STILL, false, 14)), ns(14)))
        assertNull(policy.current)
    }

    @Test
    fun `same-timestamp events in a batch yield only one effective scene`() {
        assertTrue(policy.observe(listOf(event(MotionScene.WALKING, true, 11)), ns(11)))
        assertTrue(
            policy.observe(
                listOf(
                    event(MotionScene.WALKING, false, 12),
                    event(MotionScene.RUNNING, true, 12)
                ),
                ns(12)
            )
        )
        assertEquals(MotionScene.RUNNING, policy.current)
        assertFalse(policy.observe(listOf(event(MotionScene.STILL, true, 12)), ns(12)))
    }

    private fun event(scene: MotionScene, enter: Boolean, second: Long): MotionTransition =
        MotionTransition(scene, enter, ns(second))

    private fun ns(second: Long): Long = second * 1_000_000_000L
}
