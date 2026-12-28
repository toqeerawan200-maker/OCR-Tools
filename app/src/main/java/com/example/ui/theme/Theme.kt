package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = ManuscriptTeal,
    onPrimary = Color.White,
    primaryContainer = ManuscriptTealContainer,
    onPrimaryContainer = ManuscriptTealDark,
    secondary = AntiqueBrass,
    onSecondary = Color.White,
    secondaryContainer = AntiqueBrassContainer,
    onSecondaryContainer = Color(0xFF4A2C00),
    tertiary = SageSlate,
    onTertiary = Color.White,
    tertiaryContainer = SageSlateContainer,
    onTertiaryContainer = Color(0xFF1A2E29),
    background = ParchmentBg,
    onBackground = InkCharcoal,
    surface = ParchmentSurface,
    onSurface = InkCharcoal,
    surfaceVariant = ParchmentSurfaceVariant,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F2EB),
    surfaceContainer = Color(0xFFF0EAE0),
    surfaceContainerHigh = Color(0xFFEAE2D6),
    surfaceContainerHighest = Color(0xFFE2D9CB),
    outline = ParchmentOutline,
    outlineVariant = ParchmentOutlineVariant,
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF410E0B)
)

private val DarkColorScheme = darkColorScheme(
    primary = ManuscriptTealLight,
    onPrimary = Color(0xFF003731),
    primaryContainer = ManuscriptTealContainerDark,
    onPrimaryContainer = Color(0xFFBCEBE2),
    secondary = AntiqueBrassLight,
    onSecondary = Color(0xFF422800),
    secondaryContainer = AntiqueBrassContainerDark,
    onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = SageSlateLight,
    onTertiary = Color(0xFF203530),
    tertiaryContainer = SageSlateContainerDark,
    onTertiaryContainer = Color(0xFFCFE5DF),
    background = DeepInkBg,
    onBackground = ParchmentOnDark,
    surface = DeepInkSurface,
    onSurface = ParchmentOnDark,
    surfaceVariant = DeepInkSurfaceVariant,
    onSurfaceVariant = ParchmentMutedOnDark,
    surfaceContainerLowest = Color(0xFF0C1110),
    surfaceContainerLow = Color(0xFF151C1A),
    surfaceContainer = Color(0xFF1B2421),
    surfaceContainerHigh = Color(0xFF242F2C),
    surfaceContainerHighest = Color(0xFF2E3A36),
    outline = DeepInkOutline,
    outlineVariant = DeepInkOutlineVariant,
    error = ErrorLight,
    onError = Color(0xFF601410),
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorContainerLight
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MatnNigarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    // Enforce RTL layout globally for the Urdu interface
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
            content = content
        )
    }
}
