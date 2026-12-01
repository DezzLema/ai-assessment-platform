package ru.ritg.assessmentritg.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.ritg.assessmentritg.data.model.Brand
import ru.ritg.assessmentritg.ui.theme.Gold
import ru.ritg.assessmentritg.ui.theme.Ink
import ru.ritg.assessmentritg.ui.theme.NightGold
import ru.ritg.assessmentritg.ui.theme.NightSurface
import ru.ritg.assessmentritg.ui.theme.NightText
import ru.ritg.assessmentritg.ui.theme.Paper

/**
 * Эмблема РИТГ: золотая рамка и три восходящих уровня.
 * Тот же знак, что и в иконке приложения.
 */
@Composable
fun RitgEmblem(
    modifier: Modifier = Modifier,
    gold: Color = MaterialTheme.colorScheme.tertiary
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val inset = w * 0.14f

        drawRect(
            color = gold,
            topLeft = Offset(inset, inset),
            size = Size(w - inset * 2, h - inset * 2),
            style = Stroke(width = w * 0.055f)
        )

        val barWidth = w * 0.10f
        val gap = w * 0.075f
        val left = inset + w * 0.07f
        val baseline = h * 0.74f

        listOf(0.16f, 0.24f, 0.32f).forEachIndexed { index, fraction ->
            val top = baseline - h * fraction
            drawRect(
                color = gold,
                topLeft = Offset(left + index * (barWidth + gap), top),
                size = Size(barWidth, baseline - top)
            )
        }
    }
}

/** Надзаголовок раздела: мелкий, разреженный, с заглавных букв. */
@Composable
fun Overline(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold
    )
}

/** Золотая черта-акцент под заголовком. */
@Composable
fun GoldRule(modifier: Modifier = Modifier, width: Dp = 44.dp) {
    Box(
        modifier = modifier
            .width(width)
            .height(2.dp)
            .background(MaterialTheme.colorScheme.tertiary)
    )
}

/** Карточка портала: тонкая граница вместо мягкой тени. */
@Composable
fun BrandCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

/** Статус-пилюля: «назначена», «пройдена», «срок истёк». */
@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = text.uppercase(),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/** Заголовок блока с необязательным значением справа. */
@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Overline(text, Modifier.weight(1f))
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Метка-плитка: значение и подпись — для метрик аттестации. */
@Composable
fun MetricTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Тёмная фирменная панель: эмблема, название портала и назначение.
 * Используется на экранах входа и регистрации.
 */
@Composable
fun BrandPanel(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val dark = isSystemInDarkTheme()
    val panel = if (dark) NightSurface else Ink
    val title = if (dark) NightText else Paper
    val accent = if (dark) NightGold else Gold

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(panel)
            .padding(horizontal = 24.dp, vertical = if (compact) 20.dp else 28.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RitgEmblem(modifier = Modifier.size(if (compact) 32.dp else 40.dp), gold = accent)
            Spacer(Modifier.width(12.dp))
            Column {
                Overline(
                    text = Brand.PORTAL_SUBTITLE,
                    color = title.copy(alpha = 0.55f)
                )
                Text(
                    text = Brand.SHORT_NAME,
                    style = MaterialTheme.typography.headlineSmall,
                    color = title
                )
            }
        }

        if (!compact) {
            Spacer(Modifier.height(36.dp))
            GoldRule(width = 40.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                text = Brand.TAGLINE,
                style = MaterialTheme.typography.headlineMedium,
                color = title
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = Brand.ACCESS_HINT,
                style = MaterialTheme.typography.bodySmall,
                color = title.copy(alpha = 0.62f)
            )
        }
    }
}

/** Единое оформление полей ввода: золотой фокус, тонкая граница, светлая подложка. */
@Composable
fun brandFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.tertiary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    disabledBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedLabelColor = MaterialTheme.colorScheme.tertiary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.tertiary,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant
)
