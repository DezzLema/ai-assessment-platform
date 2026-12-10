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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandOutlinedButton
import ru.ritg.assessmentritg.ui.components.BrandPrimaryButton
import ru.ritg.assessmentritg.ui.components.BrandSectionEyebrow
import ru.ritg.assessmentritg.ui.components.MetricTile
import ru.ritg.assessmentritg.ui.components.OnResume
import ru.ritg.assessmentritg.ui.components.StatusPill
import ru.ritg.assessmentritg.utils.initialsOf
import ru.ritg.assessmentritg.utils.roleLabel

@Composable
fun ProfileScreen(
    onLogoutClick: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    var showDeleteDialog by remember { mutableStateOf(false) }

    // Профиль мог быть изменён в веб-админке — обновляем при каждом возврате в приложение.
    OnResume { viewModel.loadProfile() }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Удалить аккаунт?") },
            text = {
                Text(
                    "Аккаунт будет скрыт, а результаты перестанут быть доступны. " +
                        "Данные удаляются в течение 30 дней. Это действие нельзя отменить.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.deleteAccount { onLogoutClick() }
                    }
                ) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Отмена", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))

        Text(
            text = "Профиль",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(Modifier.height(16.dp))

        when (val currentState = state) {
            is ProfileUiState.Loading -> LoadingProfile()

            is ProfileUiState.Error -> ErrorProfile(
                message = currentState.message,
                onRetryClick = viewModel::loadProfile
            )

            is ProfileUiState.Deleted -> DeletedProfile()

            is ProfileUiState.Success -> ProfileContent(
                user = currentState.user,
                stats = currentState.stats
            )
        }

        Spacer(Modifier.height(28.dp))

        BrandOutlinedButton(
            text = "Выйти из аккаунта",
            onClick = onLogoutClick,
            icon = Icons.AutoMirrored.Filled.ExitToApp,
            color = MaterialTheme.colorScheme.error
        )

        if (state !is ProfileUiState.Deleted) {
            TextButton(
                onClick = { showDeleteDialog = true },
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Text(
                    text = "Удалить аккаунт",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun DeletedProfile() {
    BrandCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Аккаунт удалён",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Данные будут удалены в течение 30 дней.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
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
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ErrorProfile(message: String, onRetryClick: () -> Unit) {
    BrandCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            BrandPrimaryButton(
                text = "Повторить",
                onClick = onRetryClick,
                modifier = Modifier.fillMaxWidth(0.6f)
            )
        }
    }
}

@Composable
private fun ProfileContent(user: UserEntity, stats: ProfileStats) {
    BrandCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initialsOf(user.fullName),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user.fullName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                StatusPill(
                    text = roleLabel(user.role),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    Spacer(Modifier.height(24.dp))

    BrandSectionEyebrow("Личные данные")
    Spacer(Modifier.height(10.dp))

    BrandCard {
        LabeledRow("ФИО", user.fullName)
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        LabeledRow("Почта", user.email)
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        LabeledRow("Роль", roleLabel(user.role))
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        LabeledRow("Направление", user.direction.ifBlank { "Не указано" })
    }

    Spacer(Modifier.height(24.dp))

    BrandSectionEyebrow("Статистика аттестаций")
    Spacer(Modifier.height(10.dp))

    BrandCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                label = "Средний балл",
                modifier = Modifier.weight(1f)
            )
        }

        if (stats.attempts == 0) {
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Попыток пока нет. Начните аттестацию, чтобы здесь появилась статистика.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LabeledRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.4f)
        )
    }
}
