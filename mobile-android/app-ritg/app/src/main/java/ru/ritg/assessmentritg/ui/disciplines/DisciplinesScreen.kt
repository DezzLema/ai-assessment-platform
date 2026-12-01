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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.model.Discipline
import ru.ritg.assessmentritg.data.model.Grade
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.Overline
import ru.ritg.assessmentritg.ui.components.StatusPill
import ru.ritg.assessmentritg.ui.theme.gradeColor
import ru.ritg.assessmentritg.ui.viewmodels.MainViewModel
import ru.ritg.assessmentritg.ui.viewmodels.UiState
import ru.ritg.assessmentritg.utils.isDeadlinePassed

@Composable
fun DisciplinesScreen(
    onDisciplineClick: (String) -> Unit,
    viewModel: MainViewModel = hiltViewModel()
) {
    val disciplinesState by viewModel.disciplinesState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.loadDisciplines()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)) {
            Overline("Личный кабинет")
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Мои аттестации",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                val count = (disciplinesState as? UiState.Success)?.data?.size
                if (count != null && count > 0) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Text(
                            text = count.toString().padStart(2, '0'),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Назначенные проверки знаний, сроки прохождения и результаты.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when (val state = disciplinesState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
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
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(state.data, key = { _, item -> item.id }) { index, discipline ->
                            DisciplineCard(
                                discipline = discipline,
                                index = index + 1,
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
    index: Int,
    onClick: () -> Unit
) {
    val bestScore = discipline.bestScore
    val passed = bestScore != null && bestScore >= Grading.PASS_SCORE
    val expired = isDeadlinePassed(discipline.deadline) && !passed

    BrandCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = index.toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(top = 3.dp, end = 10.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = discipline.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (discipline.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = discipline.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            when {
                expired -> StatusPill("Срок истёк", gradeColor(Grade.D))
                passed -> StatusPill("Пройдена", gradeColor(Grade.A))
                bestScore != null -> StatusPill("Не пройдена", gradeColor(Grade.D))
                else -> StatusPill("Назначена", MaterialTheme.colorScheme.tertiary)
            }
        }

        Spacer(Modifier.height(14.dp))

        LinearProgressIndicator(
            progress = { (bestScore ?: 0) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            color = when {
                passed -> gradeColor(Grade.A)
                bestScore != null -> gradeColor(Grade.D)
                else -> MaterialTheme.colorScheme.outline
            },
            trackColor = MaterialTheme.colorScheme.outlineVariant
        )

        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (discipline.deadline.isBlank()) {
                    "Срок не ограничен"
                } else {
                    "Срок: ${discipline.deadline}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (expired) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    bestScore == null -> "${discipline.questionsCount} вопр. • ${discipline.timeLimitMinutes} мин"
                    else -> "Результат: $bestScore%"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (bestScore != null) {
                    gradeColor(Grading.gradeFor(bestScore))
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = if (bestScore != null) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}
