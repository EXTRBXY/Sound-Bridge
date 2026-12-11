package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import io.github.extrbxy.soundbridge.R

private val lightColors = lightColorScheme(
    primaryContainer = Color(0xFF8BF8DF),
    onPrimaryContainer = Color(0xFF002019),
    surfaceContainerLow = Color(0xFFF0F5F2)
)

private val darkColors = darkColorScheme(
    primaryContainer = Color(0xFF005144),
    onPrimaryContainer = Color(0xFF8BF8DF),
    surfaceContainerLow = Color(0xFF17211E)
)

@Composable
internal fun SoundBridgeTheme(content: @Composable () -> Unit) {
    val base = if (isSystemInDarkTheme()) darkColors else lightColors
    MaterialTheme(
        colorScheme = base.copy(
            primary = colorResource(R.color.soundbridge_primary),
            onPrimary = colorResource(R.color.soundbridge_on_primary),
            surface = colorResource(R.color.soundbridge_surface),
            surfaceContainer = colorResource(R.color.soundbridge_surface_container),
            onSurfaceVariant = colorResource(R.color.soundbridge_on_surface_variant)
        ),
        content = content
    )
}
