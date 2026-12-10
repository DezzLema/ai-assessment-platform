package ru.ritg.assessmentritg.ui.disciplines

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Timer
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
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandPrimaryButton
import ru.ritg.assessmentritg.ui.components.BrandSectionTitle
import ru.ritg.assessmentritg.ui.components.InfoPill
import ru.ritg.assessmentritg.ui.components.MaterialRow
import ru.ritg.assessmentritg.ui.theme.gradeColor
import ru.ritg.assessmentritg.utils.formatFileSize
import ru.ritg.assessmentritg.utils.isAvailableFromInFuture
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
    val materialError by viewModel.materialError.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(disciplineId) {
        viewModel.load(disciplineId)
    }

    val successState = state as? DisciplineDetailUiState.Success
    val deadlinePassed = successState?.subject?.deadline?.let { isDeadlinePassed(it) } ?: false
    val notStarted = successState?.subject?.availableFrom
        ?.let { isAvailableFromInFuture(it) } ?: false
    val canStart = successState != null && !deadlinePassed && !notStarted &&
        successState.questionsToPass > 0

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "О модуле",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад",
                            tint = MaterialTheme.colorScheme.primary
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
            Surface(color = MaterialTheme.colorScheme.background) {
                Box(modifier = Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    BrandPrimaryButton(
                        text = when {
                            successState == null -> "Начать аттестацию"
                            successState.questionsToPass == 0 -> "Вопросы не добавлены"
                            deadlinePassed -> "Срок прохождения истёк"
                            notStarted -> "Доступ ещё не открыт"
                            else -> "Начать аттестацию"
                        },
                        onClick = onStartTest,
                        enabled = canStart,
                        icon = Icons.Default.PlayArrow
                    )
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
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
                    BrandPrimaryButton(
                        text = "Повторить",
                        onClick = { viewModel.load(disciplineId) },
                        modifier = Modifier.width(180.dp)
                    )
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
                    Spacer(Modifier.height(4.dp))

                    BrandCard {
                        Text(
                            text = subject.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (subject.description.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = subject.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            InfoPill(
                                icon = Icons.Outlined.Timer,
                                title = "Лимит времени",
                                value = "${subject.timeLimitMinutes} мин"
                            )
                            InfoPill(
                                icon = Icons.Outlined.HelpOutline,
                                title = "Вопросов",
                                value = if (currentState.questionsToPass == 0) {
                                    "—"
                                } else {
                                    currentState.questionsToPass.toString()
                                }
                            )
                            InfoPill(
                                icon = Icons.Outlined.CheckCircle,
                                title = "Лучший балл",
                                value = currentState.bestScore?.let { "$it%" } ?: "—"
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.CalendarToday,
                                contentDescription = null,
                                tint = if (deadlinePassed) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    deadlinePassed -> "Срок истёк — доступ к аттестации закрыт"
                                    notStarted -> "Доступ откроется ${subject.availableFrom}"
                                    subject.deadline.isBlank() -> "Срок сдачи не установлен"
                                    else -> "Срок сдачи до: ${subject.deadline}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (deadlinePassed) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    if (currentState.bestScore != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Текущий уровень: ${Grading.gradeFor(currentState.bestScore!!).label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = gradeColor(Grading.gradeFor(currentState.bestScore!!)),
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }

                    Spacer(Modifier.height(24.dp))

                    BrandSectionTitle("Материалы для подготовки")
                    Spacer(Modifier.height(10.dp))

                    if (currentState.materials.isEmpty()) {
                        Text(
                            text = "Дополнительные материалы не прикреплены",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        currentState.materials.forEach { material ->
                            MaterialRow(
                                name = material.originalName,
                                details = "${materialTypeLabel(material.mimeType, material.originalName)} • " +
                                    formatFileSize(material.sizeBytes),
                                onClick = {
                                    // Файл из веб-админки сначала скачивается, затем открывается.
                                    viewModel.prepareMaterial(material) { ready ->
                                        openMaterial(context, ready)
                                    }
                                }
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        materialError?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = "Ответы проверяет ИИ после завершения аттестации. " +
                            "Промежуточные ответы сохраняются: вопросы можно пропускать и возвращаться к ним.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}
