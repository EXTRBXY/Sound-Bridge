package io.github.extrbxy.soundbridge.device

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class PressureJournalTest {
    private val today = LocalDate.of(2026, 12, 12)

    @Test
    fun `aggregates only observed daily min and max`() {
        val history = listOf(70, 64, 71, 66).fold(emptyList<PressureDay>()) { days, value ->
            PressureJournal.observe(days, today, value)
        }
        assertEquals(listOf(PressureDay(today, 4, 64, 71)), history)
        assertEquals(history, PressureJournal.observe(history, today, 255))
    }

    @Test
    fun `does not fill missing days and retains at most seven calendar days`() {
        val oldest = PressureDay(today.minusDays(6), 1, 69, 69)
        val expired = oldest.copy(date = today.minusDays(7))
        val future = oldest.copy(date = today.plusDays(1))
        val invalid = oldest.copy(date = today.minusDays(4), maximum = 255)
        val history = listOf(oldest, expired, future, invalid)
        assertEquals(
            listOf(PressureDay(today, 1, 64, 64), oldest),
            PressureJournal.observe(history, today, 64)
        )
    }
}
