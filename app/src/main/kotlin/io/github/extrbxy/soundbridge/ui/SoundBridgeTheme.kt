package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import io.github.extrbxy.soundbridge.R

private val lightColors = lightColorScheme(
    onSurface = Color(0xFF2A211D),
    onBackground = Color(0xFF2A211D),
    surfaceContainerLowest = Color(0xFFFFFBF7),
    surfaceContainerLow = Color(0xFFF6EEE7),
    surfaceContainerHigh = Color(0xFFEDE0D6),
    surfaceContainerHighest = Color(0xFFE5D7CC),
    primaryContainer = Color(0xFFF0BE9E),
    onPrimaryContainer = Color(0xFF3C2011),
    secondary = Color(0xFF695346),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF0DCCD),
    onSecondaryContainer = Color(0xFF36271E),
    outline = Color(0xFF83736A),
    outlineVariant = Color(0xFFD4C3B8)
)

private val darkColors = darkColorScheme(
    onSurface = Color(0xFFF1E9DD),
    onBackground = Color(0xFFF1E9DD),
    surfaceContainerLowest = Color(0xFF121212),
    surfaceContainerLow = Color(0xFF20201F),
    surfaceContainerHigh = Color(0xFF2C2927),
    surfaceContainerHighest = Color(0xFF393430),
    primaryContainer = Color(0xFFCB906E),
    onPrimaryContainer = Color(0xFF2C180F),
    secondary = Color(0xFFCAB6A9),
    onSecondary = Color(0xFF312820),
    secondaryContainer = Color(0xFF44352C),
    onSecondaryContainer = Color(0xFFF0DCCD),
    outline = Color(0xFF8F8177),
    outlineVariant = Color(0xFF4E4540)
)

private val studioTypography = Typography().let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

@Composable
internal fun SoundBridgeTheme(content: @Composable () -> Unit) {
    val base = if (isSystemInDarkTheme()) darkColors else lightColors
    val surface = colorResource(R.color.soundbridge_surface)
    val primary = colorResource(R.color.soundbridge_primary)
    MaterialTheme(
        colorScheme = base.copy(
            primary = primary,
            onPrimary = colorResource(R.color.soundbridge_on_primary),
            surface = surface,
            background = surface,
            surfaceTint = primary,
            surfaceContainer = colorResource(R.color.soundbridge_surface_container),
            onSurfaceVariant = colorResource(R.color.soundbridge_on_surface_variant)
        ),
        typography = studioTypography,
        content = content
    )
}
