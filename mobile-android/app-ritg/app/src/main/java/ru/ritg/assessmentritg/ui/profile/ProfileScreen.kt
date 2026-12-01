package ru.ritg.assessmentritg.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.ui.components.MetricTile
import ru.ritg.assessmentritg.ui.components.Overline
import ru.ritg.assessmentritg.ui.theme.onPanelColor
import ru.ritg.assessmentritg.ui.theme.panelAccentColor
import ru.ritg.assessmentritg.ui.theme.panelColor
import ru.ritg.assessmentritg.utils.initialsOf
import ru.ritg.assessmentritg.utils.roleLabel

@Composable
fun ProfileScreen(
    onLogoutClick: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.loadProfile()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        Overline("Профиль")
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Личная карточка",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Данные используются в отчётах по аттестации сотрудников.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(18.dp))

        when (val currentState = state) {
            is ProfileUiState.Loading -> LoadingProfile()

            is ProfileUiState.Error -> ErrorProfile(
                message = currentState.message,
                onRetryClick = viewModel::loadProfile
            )

            is ProfileUiState.Success -> ProfileContent(
                user = currentState.user,
                stats = currentState.stats
            )
        }

        Spacer(Modifier.height(28.dp))

        OutlinedButton(
            onClick = onLogoutClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            )
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text("Выйти из портала", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun LoadingProfile() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
private fun ErrorProfile(message: String, onRetryClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onRetryClick,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("Повторить")
            }
        }
    }
}

@Composable
private fun ProfileContent(user: UserEntity, stats: ProfileStats) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = panelColor(),
        contentColor = onPanelColor()
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(58.dp),
                shape = CircleShape,
                color = panelColor(),
                border = BorderStroke(1.dp, panelAccentColor())
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initialsOf(user.fullName),
                        style = MaterialTheme.typography.titleLarge,
                        color = panelAccentColor()
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user.fullName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = onPanelColor()
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = onPanelColor().copy(alpha = 0.12f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = roleLabel(user.role).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = onPanelColor().copy(alpha = 0.85f),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(14.dp))

    InfoRow(
        icon = Icons.Outlined.WorkOutline,
        title = "Направление деятельности",
        value = user.direction.ifBlank { "Не указано" }
    )
    Spacer(Modifier.height(12.dp))
    InfoRow(
        icon = Icons.Outlined.MailOutline,
        title = "Корпоративная почта",
        value = user.email
    )

    Spacer(Modifier.height(22.dp))

    Overline("Статистика аттестаций")
    Spacer(Modifier.height(10.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile(
            value = stats.attempts.toString(),
            label = "Попыток",
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            value = stats.passedDisciplines.toString(),
            label = "Пройдено",
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            value = stats.averageScore?.let { "$it%" } ?: "—",
            label = "Средний",
            modifier = Modifier.weight(1f)
        )
    }

    if (stats.attempts == 0) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Попыток пока нет. Начните аттестацию, чтобы здесь появилась статистика.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Overline(title)
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

