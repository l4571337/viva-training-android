package de.viva.training.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = VivaLightPrimary,
    onPrimary = VivaLightOnPrimary,
    primaryContainer = VivaLightPrimaryContainer,
    onPrimaryContainer = VivaLightOnPrimaryContainer,
    background = VivaLightBackground,
    onBackground = VivaLightOnSurface,
    surface = VivaLightSurface,
    onSurface = VivaLightOnSurface,
    surfaceVariant = VivaLightSurfaceVariant,
    onSurfaceVariant = VivaLightOnSurfaceVariant,
    error = VivaLightError
)

private val DarkColors = darkColorScheme(
    primary = VivaDarkPrimary,
    onPrimary = VivaDarkOnPrimary,
    primaryContainer = VivaDarkPrimaryContainer,
    onPrimaryContainer = VivaDarkOnPrimaryContainer,
    background = VivaDarkBackground,
    onBackground = VivaDarkOnSurface,
    surface = VivaDarkSurface,
    onSurface = VivaDarkOnSurface,
    surfaceVariant = VivaDarkSurfaceVariant,
    onSurfaceVariant = VivaDarkOnSurfaceVariant,
    error = VivaDarkError
)

@Composable
fun VivaTrainingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, typography = VivaTypography, content = content)
}
