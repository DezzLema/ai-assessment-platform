package ru.ritg.assessmentritg.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// Геометрия iOS-версии РИТГ: крупные скругления карточек, капсульные кнопки.
private val RitgShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val LightColorScheme = lightColorScheme(
    primary = RitgBlue,
    onPrimary = Color.White,
    primaryContainer = RitgIce,
    onPrimaryContainer = RitgBlueDeep,
    secondary = RitgNavy,
    onSecondary = Color.White,
    secondaryContainer = RitgIceSoft,
    onSecondaryContainer = RitgNavy,
    tertiary = RitgBlue,
    onTertiary = Color.White,
    tertiaryContainer = RitgIce,
    onTertiaryContainer = RitgBlueDeep,
    background = GroupedBackground,
    onBackground = Ink,
    surface = CardWhite,
    onSurface = Ink,
    surfaceVariant = SurfaceMuted,
    onSurfaceVariant = Muted,
    outline = Hairline,
    outlineVariant = HairlineSoft,
    error = Danger,
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E3),
    onErrorContainer = Color(0xFF8A1C16),
    scrim = RitgNavy
)

private val DarkColorScheme = darkColorScheme(
    primary = RitgBlue,
    onPrimary = Color.White,
    primaryContainer = NightIce,
    onPrimaryContainer = Color(0xFF9DD8FF),
    secondary = Color(0xFF2E4355),
    onSecondary = Color.White,
    secondaryContainer = NightSurfaceAlt,
    onSecondaryContainer = NightText,
    tertiary = NightAccent,
    onTertiary = Color(0xFF00344A),
    tertiaryContainer = NightIce,
    onTertiaryContainer = Color(0xFF9DD8FF),
    background = NightBg,
    onBackground = NightText,
    surface = NightSurface,
    onSurface = NightText,
    surfaceVariant = NightSurfaceAlt,
    onSurfaceVariant = NightMuted,
    outline = NightHairline,
    outlineVariant = NightHairlineSoft,
    error = NightDanger,
    onError = Color(0xFF3A0E0E),
    errorContainer = Color(0xFF4A1D1D),
    onErrorContainer = Color(0xFFFBD9D6),
    scrim = Color.Black
)

@Composable
fun AssessmentAppRitgTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window

            // В iOS-версии РИТГ светлая шапка со светлым фоном и тёмными иконками.
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = RitgShapes,
        typography = Typography,
        content = content
    )
}
