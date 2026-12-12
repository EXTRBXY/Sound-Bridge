package io.github.extrbxy.soundbridge.adaptive

internal enum class MotionScene { VEHICLE, RUNNING, WALKING, STILL }

internal data class MotionTransition(
    val scene: MotionScene,
    val entering: Boolean,
    val timestampNanos: Long
)

internal class MotionPolicy(private val startedNanos: Long) {
    private val entered = mutableSetOf<MotionScene>()
    private var lastTimestamp = startedNanos - 1
    var current: MotionScene? = null
        private set

    fun observe(events: List<MotionTransition>, nowNanos: Long): Boolean {
        val cutoff = maxOf(startedNanos, nowNanos - 30_000_000_000L)
        val accepted = events.filter {
            it.timestampNanos in cutoff..nowNanos && it.timestampNanos > lastTimestamp
        }.sortedBy(MotionTransition::timestampNanos)
        for (event in accepted) {
            if (event.entering) entered.add(event.scene) else entered.remove(event.scene)
        }
        lastTimestamp = accepted.lastOrNull()?.timestampNanos ?: lastTimestamp
        // A brief stop or walking-like movement on a train must not win over vehicle.
        val next = MotionScene.entries.firstOrNull(entered::contains)
        val changed = next != current
        current = next
        return changed
    }
}
