package com.moneesh.digitalwellbeing.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColorScheme = lightColorScheme(

    primary = FedWellBlue,
    onPrimary = Color.White,

    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = FedWellNavy,

    secondary = FedWellNavy,
    onSecondary = Color.White,

    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = FedWellBlue,

    tertiary = FedWellTeal,
    onTertiary = FedWellNavy,

    background = FedWellBackground,
    onBackground = FedWellText,

    surface = FedWellSurface,
    onSurface = FedWellText,

    surfaceVariant = Color(0xFFE8EEF8),
    onSurfaceVariant = FedWellSecondaryText,

    outline = Color(0xFFCBD5E1),

    error = Color(0xFFDC2626),
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(

    primary = FedWellLightBlue,
    onPrimary = FedWellNavy,

    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color.White,

    secondary = FedWellLightBlue,
    onSecondary = FedWellNavy,

    secondaryContainer = Color(0xFF1E3A8A),
    onSecondaryContainer = Color.White,

    tertiary = FedWellTeal,
    onTertiary = FedWellNavy,

    background = FedWellDarkBackground,
    onBackground = Color.White,

    surface = FedWellDarkSurface,
    onSurface = Color.White,

    surfaceVariant = Color(0xFF24344D),
    onSurfaceVariant = Color(0xFFCBD5E1)
)

@Composable
fun DigitalWellbeingTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {

    val colorScheme = when {

        dynamicColor &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {

            val context = LocalContext.current

            if (darkTheme) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
        }

        darkTheme -> DarkColorScheme

        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}