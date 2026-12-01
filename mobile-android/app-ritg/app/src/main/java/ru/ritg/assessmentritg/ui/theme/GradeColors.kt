package ru.ritg.assessmentritg.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import ru.ritg.assessmentritg.data.model.Grade

/**
 * Цвет уровня аттестации в фирменной палитре:
 * A — зелёный (пройдено с запасом), B — золото, C — предупреждение, D — красный.
 */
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

/** Нейтральный цвет «ожидает прохождения». */
@Composable
fun pendingColor(): Color =
    if (isSystemInDarkTheme()) NightMuted else Muted

/** «Чернильная» панель: графит в светлой теме, тёмная поверхность в тёмной. */
@Composable
fun panelColor(): Color = if (isSystemInDarkTheme()) NightSurface else Ink

/** Текст на чернильной панели. */
@Composable
fun onPanelColor(): Color = if (isSystemInDarkTheme()) NightText else Paper

/** Золотой акцент, читаемый на чернильной панели. */
@Composable
fun panelAccentColor(): Color = if (isSystemInDarkTheme()) NightGold else Gold
