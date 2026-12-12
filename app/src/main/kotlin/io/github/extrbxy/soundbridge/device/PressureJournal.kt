package io.github.extrbxy.soundbridge.device

import java.time.LocalDate

/** Ranges of observed samples, not elapsed listening time or a calibrated exposure dose. */
internal data class PressureDay(
    val date: LocalDate,
    val count: Int,
    val minimum: Int,
    val maximum: Int
)

internal object PressureJournal {
    private const val DAYS = 7L
    private const val MAX_COUNT = 100_000

    fun recent(entries: List<PressureDay>, today: LocalDate): List<PressureDay> =
        entries.filter { day ->
            day.date in today.minusDays(DAYS - 1)..today &&
                day.count in 1..MAX_COUNT &&
                day.minimum in 0..254 && day.maximum in day.minimum..254
        }.distinctBy(PressureDay::date).sortedByDescending(PressureDay::date)

    fun observe(entries: List<PressureDay>, today: LocalDate, decibels: Int): List<PressureDay> {
        val retained = recent(entries, today)
        if (decibels !in 0..254) return retained
        val before = retained.firstOrNull { it.date == today }
        val added = if (before == null) {
            PressureDay(today, 1, decibels, decibels)
        } else {
            before.copy(
                count = (before.count + 1).coerceAtMost(MAX_COUNT),
                minimum = minOf(before.minimum, decibels),
                maximum = maxOf(before.maximum, decibels)
            )
        }
        return listOf(added) + retained.filterNot { it.date == today }
    }
}
