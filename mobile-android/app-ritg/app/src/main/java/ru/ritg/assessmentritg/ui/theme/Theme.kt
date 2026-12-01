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

/** Геометрия портала: сдержанные, почти прямые углы вместо «мягких» студенческих карточек. */
private val RitgShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

private val LightColorScheme = lightColorScheme(
    primary = Ink,
    onPrimary = Color.White,
    primaryContainer = GoldPale,
    onPrimaryContainer = Ink,
    secondary = InkSoft,
    onSecondary = Color.White,
    secondaryContainer = CardMuted,
    onSecondaryContainer = Ink,
    tertiary = GoldDeep,
    onTertiary = Color.White,
    tertiaryContainer = GoldPale,
    onTertiaryContainer = Ink,
    background = Paper,
    onBackground = Ink,
    surface = CardWhite,
    onSurface = Ink,
    surfaceVariant = CardMuted,
    onSurfaceVariant = Muted,
    outline = Hairline,
    outlineVariant = HairlineSoft,
    error = Danger,
    onError = Color.White,
    errorContainer = Color(0xFFF6DEDA),
    onErrorContainer = Color(0xFF5A1717),
    scrim = Ink
)

private val DarkColorScheme = darkColorScheme(
    primary = NightGold,
    onPrimary = Color(0xFF1A1408),
    primaryContainer = NightGoldDeep,
    onPrimaryContainer = Color(0xFFF0DFB8),
    secondary = Color(0xFFB9C0C7),
    onSecondary = NightBg,
    secondaryContainer = NightSurfaceAlt,
    onSecondaryContainer = NightText,
    tertiary = NightGold,
    onTertiary = Color(0xFF1A1408),
    tertiaryContainer = NightGoldDeep,
    onTertiaryContainer = Color(0xFFF0DFB8),
    background = NightBg,
    onBackground = NightText,
    surface = NightSurface,
    onSurface = NightText,
    surfaceVariant = NightSurfaceAlt,
    onSurfaceVariant = NightMuted,
    outline = NightHairline,
    outlineVariant = Color(0xFF272C33),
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
            // Статус-бар — фирменный графит с золотой шапкой портала, навигация — фон темы.
            window.statusBarColor = if (darkTheme) NightBg.toArgb() else Ink.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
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
