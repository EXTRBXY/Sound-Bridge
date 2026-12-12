package io.github.extrbxy.soundbridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R

internal enum class SonyGuide(val url: String) {
    RESTART("https://helpguide.sony.net/mdr/2984/v1/en/contents/TP1001863306.html"),
    FACTORY_RESET("https://helpguide.sony.net/mdr/2984/v1/en/contents/TP1001863305.html"),
    LE_AUDIO("https://helpguide.sony.net/mdr/2984/v1/en/contents/TP1001872731.html")
}

@Composable
internal fun MaintenanceCard(
    sonyAvailable: Boolean,
    onOpenSony: () -> Unit,
    onOpenGuide: (SonyGuide) -> Unit
) {
    StudioCard {
        Text(
            stringResource(R.string.maintenance_title),
            style = MaterialTheme.typography.titleLarge
        )
        Text(stringResource(R.string.maintenance_firmware))
        TextButton(onClick = onOpenSony, enabled = sonyAvailable) {
            Text(stringResource(R.string.open_sony))
        }
        Text(stringResource(R.string.maintenance_restart))
        TextButton(onClick = { onOpenGuide(SonyGuide.RESTART) }) {
            Text(stringResource(R.string.maintenance_restart_guide))
        }
        Text(stringResource(R.string.maintenance_factory_reset))
        TextButton(onClick = { onOpenGuide(SonyGuide.FACTORY_RESET) }) {
            Text(stringResource(R.string.maintenance_factory_guide))
        }
    }
}
