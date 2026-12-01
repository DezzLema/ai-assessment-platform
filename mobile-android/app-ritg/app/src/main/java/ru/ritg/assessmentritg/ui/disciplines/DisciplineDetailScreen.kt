package ru.ritg.assessmentritg.ui.disciplines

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.ui.components.MetricTile
import ru.ritg.assessmentritg.ui.components.MaterialRow
import ru.ritg.assessmentritg.ui.components.Overline
import ru.ritg.assessmentritg.ui.theme.gradeColor
import ru.ritg.assessmentritg.utils.formatFileSize
import ru.ritg.assessmentritg.utils.isDeadlinePassed
import ru.ritg.assessmentritg.utils.materialTypeLabel
import ru.ritg.assessmentritg.utils.openMaterial

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisciplineDetailScreen(
    disciplineId: String,
    onStartTest: () -> Unit,
    onBackClick: () -> Unit = {},
    viewModel: DisciplineDetailViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(disciplineId) {
        viewModel.load(disciplineId)
    }

    val successState = state as? DisciplineDetailUiState.Success
    val deadlinePassed = successState?.subject?.deadline?.let { isDeadlinePassed(it) } ?: false
    val canStart = successState != null && !deadlinePassed && successState.questionsToPass > 0

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Аттестация",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(modifier = Modifier.padding(16.dp)) {
                        Button(
                            onClick = onStartTest,
                            enabled = canStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    successState == null -> "Начать аттестацию"
                                    successState.questionsToPass == 0 -> "Вопросы не добавлены"
                                    deadlinePassed -> "Срок прохождения истёк"
                                    else -> "Начать аттестацию"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        when (val currentState = state) {
            is DisciplineDetailUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
                }
            }

            is DisciplineDetailUiState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = currentState.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.load(disciplineId) },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("Повторить")
                    }
                }
            }

            is DisciplineDetailUiState.Success -> {
                val subject = currentState.subject
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    Overline("Аттестация")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = subject.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (subject.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = subject.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(20.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            value = "${subject.timeLimitMinutes} мин",
                            label = "Время",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            value = if (currentState.questionsToPass == 0) {
                                "—"
                            } else {
                                currentState.questionsToPass.toString()
                            },
                            label = "Вопросов",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            value = currentState.bestScore?.let { "$it%" } ?: "—",
                            label = "Результат",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = if (deadlinePassed) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (deadlinePassed) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Event,
                                contentDescription = null,
                                tint = if (deadlinePassed) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Overline(
                                    "Срок прохождения",
                                    color = if (deadlinePassed) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Text(
                                    text = when {
                                        deadlinePassed -> "Срок истёк — доступ к аттестации закрыт"
                                        subject.deadline.isBlank() -> "Не ограничен"
                                        else -> "до ${subject.deadline}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (deadlinePassed) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }

                    if (currentState.bestScore != null) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Текущий уровень: ${Grading.gradeFor(currentState.bestScore!!).label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = gradeColor(Grading.gradeFor(currentState.bestScore!!))
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(16.dp))

                    Overline("Материалы для подготовки")
                    Spacer(Modifier.height(8.dp))

                    if (currentState.materials.isEmpty()) {
                        Text(
                            text = "Материалы не прикреплены",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        currentState.materials.forEach { material ->
                            MaterialRow(
                                name = material.originalName,
                                details = "${materialTypeLabel(material.mimeType, material.originalName)} • " +
                                    formatFileSize(material.sizeBytes),
                                onClick = { openMaterial(context, material) }
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Text(
                        text = "Ответы проверяет ИИ после завершения аттестации. " +
                            "Промежуточные ответы сохраняются: вопросы можно пропускать и возвращаться к ним.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}
