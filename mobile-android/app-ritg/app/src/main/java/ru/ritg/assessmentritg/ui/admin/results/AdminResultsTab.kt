package ru.ritg.assessmentritg.ui.admin.results

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.model.Grade
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandSectionEyebrow
import ru.ritg.assessmentritg.ui.components.OnResume
import ru.ritg.assessmentritg.ui.components.StatusPill
import ru.ritg.assessmentritg.ui.theme.gradeColor
import ru.ritg.assessmentritg.ui.theme.onPanelColor
import ru.ritg.assessmentritg.ui.theme.panelColor
import ru.ritg.assessmentritg.utils.formatDateTime
import ru.ritg.assessmentritg.utils.initialsOf
import ru.ritg.assessmentritg.utils.pluralRu

@Composable
fun AdminResultsTab(viewModel: AdminResultsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    // Результаты попыток могли пополниться с других клиентов — обновляем на каждом resume.
    OnResume { viewModel.load() }

    val details = state.details
    if (details != null || state.detailsLoading) {
        AttemptDetailsDialog(
            details = details,
            isLoading = state.detailsLoading && details == null,
            onDismiss = viewModel::closeDetails
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                BrandSectionEyebrow("Аналитика")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Результаты аттестаций",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Кто и на каком уровне прошёл проверку",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = viewModel::load) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Обновить",
                    tint = MaterialTheme.colorScheme.tertiary
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        when {
            state.isLoading -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
            }

            state.error != null -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                ErrorState(
                    message = state.error.orEmpty(),
                    onRetry = viewModel::load
                )
            }

            else -> {
                val filteredAttempts = state.filteredAttempts
                val summary = remember(filteredAttempts) {
                    ResultsAggregator.summarize(filteredAttempts)
                }
                val groupedResults = remember(filteredAttempts, state.groupBy) {
                    when (state.groupBy) {
                        ResultsGroupBy.DISCIPLINE -> GroupedResults.BySubject(
                            ResultsAggregator.bySubjects(filteredAttempts)
                        )

                        ResultsGroupBy.DIRECTION -> GroupedResults.ByDirection(
                            ResultsAggregator.byDirections(filteredAttempts)
                        )

                        ResultsGroupBy.STUDENT -> GroupedResults.ByStudent(
                            ResultsAggregator.byStudents(filteredAttempts)
                        )
                    }
                }

                SummaryCard(summary)
                Spacer(Modifier.height(10.dp))
                GroupByRow(selected = state.groupBy, onSelect = viewModel::setGroupBy)
                Spacer(Modifier.height(6.dp))
                FiltersRow(state = state, viewModel = viewModel)
                Spacer(Modifier.height(10.dp))

                if (filteredAttempts.isEmpty()) {
                    EmptyState(
                        hasFilters = state.hasFilters,
                        onReset = viewModel::resetFilters
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        when (groupedResults) {
                            is GroupedResults.BySubject -> items(
                                items = groupedResults.groups,
                                key = { it.subjectId }
                            ) { SubjectResultCard(it, viewModel::openDetailsFor) }

                            is GroupedResults.ByDirection -> items(
                                items = groupedResults.groups,
                                key = { it.direction }
                            ) { DirectionResultCard(it) }

                            is GroupedResults.ByStudent -> items(
                                items = groupedResults.groups,
                                key = { it.userId }
                            ) { StudentResultCard(it, viewModel::openDetailsFor) }
                        }
                    }
                }
            }
        }
    }
}

private sealed interface GroupedResults {
    data class BySubject(val groups: List<SubjectResults>) : GroupedResults
    data class ByDirection(val groups: List<DirectionResults>) : GroupedResults
    data class ByStudent(val groups: List<StudentResults>) : GroupedResults
}

@Composable
private fun SummaryCard(summary: ResultsSummary) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = panelColor()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                PanelStat(
                    label = "Попыток",
                    value = summary.attemptsCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                PanelStat(
                    label = "Сотрудников",
                    value = summary.studentsCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                PanelStat(
                    label = "Средний",
                    value = if (summary.attemptsCount == 0) "—" else "${summary.averageScore}%",
                    modifier = Modifier.weight(1f)
                )
                PanelStat(
                    label = "Прошли",
                    value = summary.passedCount.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Уровни: A — от 85%, B — 70–84%, C — ${Grading.PASS_SCORE}–69%, D — ниже ${Grading.PASS_SCORE}%",
                style = MaterialTheme.typography.labelSmall,
                color = onPanelColor().copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
private fun PanelStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            color = onPanelColor()
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = onPanelColor().copy(alpha = 0.55f)
        )
    }
}

@Composable
private fun GroupByRow(selected: ResultsGroupBy, onSelect: (ResultsGroupBy) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ResultsGroupBy.entries.forEach { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(option) },
                label = {
                    Text(option.label, style = MaterialTheme.typography.labelMedium)
                },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun FiltersRow(state: AdminResultsState, viewModel: AdminResultsViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterDropdownChip(
            label = state.subjects.firstOrNull { it.id == state.subjectFilterId }?.title
                ?: "Все аттестации",
            active = state.subjectFilterId != null,
            options = listOf<Pair<Int?, String>>(null to "Все аттестации") +
                state.subjects.map { it.id to it.title },
            onSelect = viewModel::setSubjectFilter
        )
        FilterDropdownChip(
            label = state.directionFilter ?: "Все направления",
            active = state.directionFilter != null,
            options = listOf<Pair<String?, String>>(null to "Все направления") +
                state.directions.map { it to it },
            onSelect = viewModel::setDirectionFilter
        )
    }
}

@Composable
private fun <T> FilterDropdownChip(
    label: String,
    active: Boolean,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        FilterChip(
            selected = active,
            onClick = { expanded = true },
            label = {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            shape = CircleShape,
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.widthIn(max = 240.dp)
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun EmptyState(hasFilters: Boolean, onReset: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasFilters) {
                "По выбранным фильтрам ничего нет"
            } else {
                "Результатов пока нет"
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (hasFilters) {
                "Измените аттестацию или направление в фильтрах."
            } else {
                "Результаты появятся после первой завершённой аттестации."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (hasFilters) {
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onReset,
                shape = CircleShape
            ) {
                Text("Сбросить фильтры")
            }
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(24.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onRetry,
            shape = CircleShape
        ) {
            Text("Повторить")
        }
    }
}

@Composable
private fun SubjectResultCard(
    group: SubjectResults,
    onOpenDetails: (Int, Int) -> Unit
) {
    BrandCard {
        Text(
            text = group.subjectTitle,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = "${group.students.size} ${pluralRu(group.students.size, "сотрудник", "сотрудника", "сотрудников")} · " +
                "${group.attemptsCount} ${pluralRu(group.attemptsCount, "попытка", "попытки", "попыток")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Прошли: ${group.passedCount} из ${group.students.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
            Text(
                text = "Средний результат: ${group.averageScore}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        group.students.forEach { student ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDetails(student.userId, group.subjectId) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = student.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${student.direction} · попыток: ${student.attemptsCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (student.needsReview) {
                    StatusPill(
                        text = "Ожидает проверки",
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = "${student.bestScore}%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = gradeColor(student.grade)
                )
                Spacer(Modifier.width(8.dp))
                GradeBadge(student.grade)
            }
        }
    }
}

@Composable
private fun DirectionResultCard(group: DirectionResults) {
    BrandCard {
        Text(
            text = group.direction,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = "${group.studentsCount} ${pluralRu(group.studentsCount, "сотрудник", "сотрудника", "сотрудников")} · " +
                "${group.attemptsCount} ${pluralRu(group.attemptsCount, "попытка", "попытки", "попыток")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Прошли: ${group.passedStudentsCount} из ${group.studentsCount}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
            Text(
                text = "Средний результат: ${group.averageScore}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        group.disciplines.forEach { discipline ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = discipline.subjectTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Попыток: ${discipline.attemptsCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${discipline.averageScore}%",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = gradeColor(Grading.gradeFor(discipline.averageScore))
                    )
                    Text(
                        text = "Прошли ${discipline.passedCount} из ${discipline.studentsCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StudentResultCard(
    group: StudentResults,
    onOpenDetails: (Int, Int) -> Unit
) {
    BrandCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initialsOf(group.name),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = group.direction,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Средний: ${group.averageScore}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = "Пройдено: ${group.passedSubjectsCount}/${group.disciplines.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        group.disciplines.forEach { discipline ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDetails(group.userId, discipline.subjectId) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = discipline.subjectTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Попыток: ${discipline.attemptsCount} · " +
                            formatDateTime(discipline.lastAttemptAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (discipline.needsReview) {
                    StatusPill(
                        text = "Ожидает проверки",
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = "${discipline.bestScore}%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = gradeColor(discipline.grade)
                )
                Spacer(Modifier.width(8.dp))
                GradeBadge(discipline.grade)
            }
        }
    }
}

@Composable
private fun GradeBadge(grade: Grade) {
    StatusPill(text = grade.shortLabel, color = gradeColor(grade))
}
