package io.github.extrbxy.soundbridge.device

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps only daily aggregates. App preferences are excluded from backup and transfer. */
internal class PressureJournalStore(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("pressure_journal", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean(KEY_ENABLED, false))
        private set
    var entries by mutableStateOf(read())
        private set
    private var saveJob: Job? = null

    init {
        if (prefs.contains(KEY_ENTRIES)) write()
    }

    fun configureRecording(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        refresh()
        if (!value) flush()
    }

    fun observe(level: SoundPressure.Level) {
        if (!enabled) return
        val result = PressureJournal.observe(entries, LocalDate.now(), level.decibels)
        if (result == entries) return
        entries = result
        if (saveJob == null) {
            saveJob = scope.launch {
                delay(30_000)
                saveJob = null
                write()
            }
        }
    }

    fun refresh() {
        val result = PressureJournal.recent(entries, LocalDate.now())
        if (result == entries) return
        entries = result
        saveJob?.cancel()
        saveJob = null
        write()
    }

    fun flush() {
        if (saveJob == null) return
        saveJob?.cancel()
        saveJob = null
        write()
    }

    fun clear() {
        saveJob?.cancel()
        saveJob = null
        entries = emptyList()
        prefs.edit().remove(KEY_ENTRIES).apply()
    }

    private fun read(): List<PressureDay> {
        val entries = prefs.getString(
            KEY_ENTRIES,
            null
        )?.lineSequence()?.take(7)?.mapNotNull { row ->
            val values = row.split(',')
            if (values.size != 4) return@mapNotNull null
            val epochDay = values[0].toLongOrNull() ?: return@mapNotNull null
            val today = LocalDate.now()
            if (epochDay !in (today.toEpochDay() - 6)..today.toEpochDay()) return@mapNotNull null
            val count = values[1].toIntOrNull() ?: return@mapNotNull null
            val minimum = values[2].toIntOrNull() ?: return@mapNotNull null
            val maximum = values[3].toIntOrNull() ?: return@mapNotNull null
            PressureDay(LocalDate.ofEpochDay(epochDay), count, minimum, maximum)
        }?.toList().orEmpty()
        return PressureJournal.recent(entries, LocalDate.now())
    }

    private fun write() {
        val rows = entries.joinToString("\n") { day ->
            "${day.date.toEpochDay()},${day.count},${day.minimum},${day.maximum}"
        }
        val edit = prefs.edit()
        if (rows.isEmpty()) edit.remove(KEY_ENTRIES) else edit.putString(KEY_ENTRIES, rows)
        edit.apply()
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_ENTRIES = "daily_ranges"
    }
}
