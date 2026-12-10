package ru.ritg.assessmentritg.ui.disciplines

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.model.Discipline
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandHeaderBanner
import ru.ritg.assessmentritg.ui.components.BrandSectionEyebrow
import ru.ritg.assessmentritg.ui.components.OnResume
import ru.ritg.assessmentritg.ui.components.StatusPill
import ru.ritg.assessmentritg.ui.components.TagBadge
import ru.ritg.assessmentritg.ui.theme.gradeColor
import ru.ritg.assessmentritg.ui.viewmodels.MainViewModel
import ru.ritg.assessmentritg.ui.viewmodels.UiState
import ru.ritg.assessmentritg.utils.isDeadlinePassed
import ru.ritg.assessmentritg.data.model.Grade

@Composable
fun DisciplinesScreen(
    onDisciplineClick: (String) -> Unit,
    viewModel: MainViewModel = hiltViewModel()
) {
    val disciplinesState by viewModel.disciplinesState.collectAsState()

    // Первый показ и каждый возврат в приложение: кэш + свежие данные с сервера.
    OnResume { viewModel.loadDisciplines() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Text(
            text = "Аттестация",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)
        )

        when (val state = disciplinesState) {
            is UiState.Idle, is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            is UiState.Error -> {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Не удалось загрузить аттестации",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is UiState.Success -> {
                if (state.data.isEmpty()) {
                    EmptyDisciplines()
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item { BrandHeaderBanner() }
                        item {
                            BrandSectionEyebrow(
                                text = "Доступные направления оценки",
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        itemsIndexed(state.data, key = { _, item -> item.id }) { _, discipline ->
                            DisciplineCard(
                                discipline = discipline,
                                onClick = { onDisciplineClick(discipline.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDisciplines() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Аттестации не назначены",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Когда администратор назначит проверку, она появится здесь.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DisciplineCard(
    discipline: Discipline,
    onClick: () -> Unit
) {
    val bestScore = discipline.bestScore
    val passed = bestScore != null && bestScore >= Grading.PASS_SCORE
    val expired = isDeadlinePassed(discipline.deadline) && !passed

    BrandCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.size(12.dp))

            Text(
                text = discipline.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Spacer(Modifier.size(8.dp))

            when {
                expired -> StatusPill("Срок истёк", gradeColor(Grade.D))
                bestScore != null -> StatusPill("$bestScore%", MaterialTheme.colorScheme.primary)
                else -> StatusPill("Открыто", MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (discipline.description.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = discipline.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            TagBadge(
                icon = Icons.Outlined.Timer,
                text = "${discipline.timeLimitMinutes} мин"
            )
            Spacer(Modifier.size(8.dp))
            TagBadge(
                icon = Icons.Outlined.HelpOutline,
                text = "${discipline.questionsCount} вопр."
            )
            Spacer(Modifier.weight(1f))
            if (discipline.deadline.isNotBlank()) {
                Text(
                    text = "до ${discipline.deadline}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (expired) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
