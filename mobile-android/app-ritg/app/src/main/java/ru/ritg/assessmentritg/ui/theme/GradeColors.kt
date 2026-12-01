package ru.ritg.assessmentritg.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import ru.ritg.assessmentritg.data.model.Grade

@Composable
fun gradeColor(grade: Grade): Color {
    val dark = isSystemInDarkTheme()
    return when (grade) {
        Grade.A -> if (dark) NightSuccess else Success
        Grade.B -> if (dark) NightGold else GoldDeep
        Grade.C -> if (dark) NightWarning else Warning
        Grade.D -> if (dark) NightDanger else Danger
    }
}

@Composable
fun pendingColor(): Color =
    if (isSystemInDarkTheme()) NightMuted else Muted

@Composable
fun panelColor(): Color = if (isSystemInDarkTheme()) NightSurface else Ink

@Composable
fun onPanelColor(): Color = if (isSystemInDarkTheme()) NightText else Paper

@Composable
fun panelAccentColor(): Color = if (isSystemInDarkTheme()) NightGold else Gold
