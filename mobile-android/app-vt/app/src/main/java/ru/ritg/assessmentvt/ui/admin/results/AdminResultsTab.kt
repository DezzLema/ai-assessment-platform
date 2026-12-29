package ru.ritg.assessmentvt.ui.admin.results

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentvt.data.model.Grade
import ru.ritg.assessmentvt.data.model.Grading
import ru.ritg.assessmentvt.utils.formatDateTime
import ru.ritg.assessmentvt.utils.initialsOf
import ru.ritg.assessmentvt.utils.pluralRu

// Вкладка результатов: сводка, фильтры и срезы.
@Composable
fun AdminResultsTab(viewModel: AdminResultsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.load()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Результаты тестирования",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Кто и на какую оценку прошёл",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = viewModel::load) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Обновить",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when {
            state.isLoading -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            state.error != null -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                ErrorState(
                    message = state.error.orEmpty(),
                    onRetry = viewModel::load
                )
            }

            else -> {
                val filteredAttempts = state.filteredAttempts
                val summary = remember(filteredAttempts) { ResultsAggregator.summarize(filteredAttempts) }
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
                Spacer(modifier = Modifier.height(10.dp))
                GroupByRow(selected = state.groupBy, onSelect = viewModel::setGroupBy)
                Spacer(modifier = Modifier.height(4.dp))
                FiltersRow(state = state, viewModel = viewModel)
                Spacer(modifier = Modifier.height(8.dp))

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
                            ) { SubjectResultCard(it, onOpenAnswers = viewModel::openAnswers) }

                            is GroupedResults.ByDirection -> items(
                                items = groupedResults.groups,
                                key = { it.direction }
                            ) { DirectionResultCard(it) }

                            is GroupedResults.ByStudent -> items(
                                items = groupedResults.groups,
                                key = { it.userId }
                            ) { StudentResultCard(it, onOpenAnswers = viewModel::openAnswers) }
                        }
                    }
                }
            }
        }
    }

    val answersTarget = state.answersTarget
    if (answersTarget != null) {
        StudentAnswersDialog(
            target = answersTarget,
            attempts = state.answers,
            dialogByAttempt = state.dialogByAttempt,
            isLoading = state.answersLoading,
            onDismiss = viewModel::closeAnswers
        )
    }
}

private sealed interface GroupedResults {
    data class BySubject(val groups: List<SubjectResults>) : GroupedResults
    data class ByDirection(val groups: List<DirectionResults>) : GroupedResults
    data class ByStudent(val groups: List<StudentResults>) : GroupedResults
}

// Карточка со сводкой по всем попыткам.
@Composable
private fun SummaryCard(summary: ResultsSummary) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                SummaryStat(
                    label = "Попыток",
                    value = summary.attemptsCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                SummaryStat(
                    label = "Студентов",
                    value = summary.studentsCount.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                SummaryStat(
                    label = "Средний балл",
                    value = if (summary.attemptsCount == 0) "—" else "${summary.averageScore}%",
                    modifier = Modifier.weight(1f)
                )
                SummaryStat(
                    label = "Сдали",
                    value = summary.passedCount.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Оценка: 5 — от 85%, 4 — 70–84%, 3 — 60–69%, 2 — ниже 60%",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// Одно число в сводке.
@Composable
private fun SummaryStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Переключатель группировки.
@Composable
private fun GroupByRow(
    selected: ResultsGroupBy,
    onSelect: (ResultsGroupBy) -> Unit
) {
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
                label = { Text(option.label, fontSize = 12.sp) }
            )
        }
    }
}

// Строка фильтров по предмету и направлению.
@Composable
private fun FiltersRow(
    state: AdminResultsState,
    viewModel: AdminResultsViewModel
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterDropdownChip(
            label = state.subjects.firstOrNull { it.assessmentId == state.subjectFilterId }?.title
                ?: "Все дисциплины",
            active = state.subjectFilterId != null,
            options = listOf<Pair<String?, String>>(null to "Все дисциплины") +
                state.subjects.map { it.assessmentId to it.title },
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

// Выпадающий фильтр.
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
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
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

// Заглушка, когда результатов нет.
@Composable
private fun EmptyState(hasFilters: Boolean, onReset: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (hasFilters) "По выбранным фильтрам ничего нет" else "Пока нет результатов",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (hasFilters) {
                "Попробуйте изменить дисциплину или направление"
            } else {
                "Результаты появятся после первой завершённой попытки"
            },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (hasFilters) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onReset) {
                Text("Сбросить фильтры")
            }
        }
    }
}

// Ошибка загрузки с кнопкой повтора.
@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(24.dp)
    ) {
        Text(
            text = message,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onRetry) {
            Text("Повторить")
        }
    }
}

// Срез по предмету.
@Composable
private fun SubjectResultCard(
    group: SubjectResults,
    onOpenAnswers: (userId: String, subjectId: String, studentName: String, subjectTitle: String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = group.subjectTitle,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${group.students.size} ${pluralRu(group.students.size, "студент", "студента", "студентов")} • " +
                    "${group.attemptsCount} ${pluralRu(group.attemptsCount, "попытка", "попытки", "попыток")}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Сдали: ${group.passedCount} из ${group.students.size}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Средний балл: ${group.averageScore}%",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            group.students.forEach { student ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpenAnswers(
                                student.userId,
                                group.subjectId,
                                student.name,
                                group.subjectTitle
                            )
                        }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = student.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${student.direction} • попыток: ${student.attemptsCount}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (student.needsReview) {
                        ReviewPill()
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = student.bestScore?.let { "$it%" } ?: "—",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = student.grade?.let { gradeColor(it) }
                            ?: MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    student.grade?.let { GradeBadge(it) }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Показать ответы",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

// Срез по направлению.
@Composable
private fun DirectionResultCard(group: DirectionResults) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = group.direction,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${group.studentsCount} ${pluralRu(group.studentsCount, "студент", "студента", "студентов")} • " +
                    "${group.attemptsCount} ${pluralRu(group.attemptsCount, "попытка", "попытки", "попыток")}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Сдали: ${group.passedStudentsCount} из ${group.studentsCount}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Средний балл: ${group.averageScore}%",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            group.disciplines.forEach { discipline ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = discipline.subjectTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Попыток: ${discipline.attemptsCount}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${discipline.averageScore}%",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = gradeColor(Grading.gradeFor(discipline.averageScore))
                        )
                        Text(
                            text = "Сдали ${discipline.passedCount} из ${discipline.studentsCount}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// Срез по студенту.
@Composable
private fun StudentResultCard(
    group: StudentResults,
    onOpenAnswers: (userId: String, subjectId: String, studentName: String, subjectTitle: String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initialsOf(group.name),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = group.direction,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Средний: ${group.averageScore}%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Сдано: ${group.passedSubjectsCount}/${group.disciplines.size}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            group.disciplines.forEach { discipline ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpenAnswers(
                                group.userId,
                                discipline.subjectId,
                                group.name,
                                discipline.subjectTitle
                            )
                        }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = discipline.subjectTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Попыток: ${discipline.attemptsCount} • ${formatDateTime(discipline.lastAttemptAt)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (discipline.needsReview) {
                        ReviewPill()
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = discipline.bestScore?.let { "$it%" } ?: "—",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = discipline.grade?.let { gradeColor(it) }
                            ?: MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    discipline.grade?.let { GradeBadge(it) }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Показать ответы",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

// Метка «ожидает проверки».
@Composable
private fun ReviewPill() {
    Surface(
        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = "Ожидает проверки",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

// Плашка с оценкой.
@Composable
internal fun GradeBadge(grade: Grade) {
    val color = gradeColor(grade)
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = grade.shortLabel,
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

// Цвет оценки.
internal fun gradeColor(grade: Grade): Color = when (grade) {
    Grade.EXCELLENT -> Color(0xFF2E7D32)
    Grade.GOOD -> Color(0xFF1565C0)
    Grade.SATISFACTORY -> Color(0xFFEF6C00)
    Grade.FAILED -> Color(0xFFC62828)
}
