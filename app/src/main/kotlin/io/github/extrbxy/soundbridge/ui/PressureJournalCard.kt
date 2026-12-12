package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.PressureJournalStore
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun PressureJournalCard(journal: PressureJournalStore, meterPinned: Boolean) {
    var confirmClear by remember { mutableStateOf(false) }
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    StudioCard {
        StudioHeading(R.string.pressure_history_title)
        Text(
            stringResource(R.string.pressure_history_explanation),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingSwitch(
            R.string.pressure_history_enabled,
            journal.enabled,
            true,
            journal::configureRecording
        )
        if (!meterPinned) Text(stringResource(R.string.studio_pressure_pin_hint))
        if (journal.entries.isEmpty()) {
            Text(stringResource(R.string.pressure_history_empty))
        } else {
            for (day in journal.entries) {
                Text(
                    stringResource(
                        R.string.pressure_history_day,
                        dateFormat.format(day.date),
                        day.minimum,
                        day.maximum,
                        day.count
                    )
                )
            }
            TextButton(onClick = { confirmClear = true }) {
                Text(stringResource(R.string.pressure_history_clear))
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.pressure_history_clear_title)) },
            text = { Text(stringResource(R.string.pressure_history_clear_note)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    journal.clear()
                }) {
                    Text(stringResource(R.string.pressure_history_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}
