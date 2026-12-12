package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.extrbxy.soundbridge.R

@Composable
internal fun StudioLayoutEntry(onOpen: () -> Unit) {
    StudioCard {
        Text(
            stringResource(R.string.studio_layout_title),
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            stringResource(R.string.studio_layout_summary),
            style = MaterialTheme.typography.bodyMedium
        )
        TextButton(onClick = onOpen) {
            Text(stringResource(R.string.studio_layout_edit))
        }
    }
}

@Composable
internal fun StudioLayoutEditor(layout: StudioLayout, onLayout: (StudioLayout) -> Unit) {
    Text(
        stringResource(R.string.studio_layout_title),
        style = MaterialTheme.typography.headlineMedium
    )
    StudioCard {
        Text(
            stringResource(R.string.studio_layout_home_group),
            style = MaterialTheme.typography.titleLarge
        )
        if (layout.visible.isEmpty()) Text(stringResource(R.string.studio_layout_empty))
        for ((index, tile) in layout.visible.withIndex()) {
            key(tile) {
                val name = stringResource(tile.label)
                if (index != 0) HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(
                        enabled = index > 0,
                        onClick = { onLayout(layout.move(tile, -1)) }
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_studio_arrow_up),
                            stringResource(R.string.studio_layout_up, name)
                        )
                    }
                    IconButton(
                        enabled = index < layout.visible.lastIndex,
                        onClick = { onLayout(layout.move(tile, 1)) }
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_studio_arrow_down),
                            stringResource(R.string.studio_layout_down, name)
                        )
                    }
                }
                TextButton(onClick = { onLayout(layout.hide(tile)) }) {
                    Text(stringResource(R.string.studio_layout_hide, name))
                }
            }
        }
    }
    if (layout.hidden.isNotEmpty()) {
        StudioCard {
            Text(
                stringResource(R.string.studio_layout_settings_group),
                style = MaterialTheme.typography.titleLarge
            )
            for ((index, tile) in layout.hidden.withIndex()) {
                key(tile) {
                    if (index != 0) HorizontalDivider()
                    val name = stringResource(tile.label)
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { onLayout(layout.show(tile)) }) {
                        Text(stringResource(R.string.studio_layout_show, name))
                    }
                }
            }
        }
    }
    if (layout != StudioLayout.DEFAULT) {
        TextButton(onClick = { onLayout(StudioLayout.DEFAULT) }) {
            Text(stringResource(R.string.studio_layout_reset))
        }
    }
}

private val StudioTile.label: Int get() = when (this) {
    StudioTile.CONNECTION -> R.string.studio_layout_connection
    StudioTile.AMBIENT -> R.string.studio_layout_ambient
    StudioTile.EQUALIZER -> R.string.studio_layout_equalizer
    StudioTile.PRESSURE -> R.string.pressure_title
}
