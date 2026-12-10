package ru.ritg.assessmentritg.ui.exam

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.model.ExamState
import ru.ritg.assessmentritg.data.model.Grade
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandPrimaryButton
import ru.ritg.assessmentritg.ui.components.BrandSectionEyebrow
import ru.ritg.assessmentritg.ui.components.StatusPill
import ru.ritg.assessmentritg.ui.components.brandFieldColors
import ru.ritg.assessmentritg.ui.theme.gradeColor
import ru.ritg.assessmentritg.ui.viewmodels.ExamViewModel
import ru.ritg.assessmentritg.utils.VoiceManager

@Composable
fun ExamScreen(
    disciplineId: String,
    onFinish: () -> Unit,
    viewModel: ExamViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(state.currentQuestionIndex) {
        if (state.questions.isNotEmpty()) {
            listState.animateScrollToItem(state.currentQuestionIndex)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadExam(disciplineId)
    }

    val voiceManager = remember {
        VoiceManager(
            context = context,
            onSpeechResult = { recognizedText ->
                val snapshot = viewModel.state.value
                val currentQuestion = snapshot.questions.getOrNull(snapshot.currentQuestionIndex)
                if (currentQuestion != null) {
                    val currentAnswer = snapshot.answers[currentQuestion.id] ?: ""
                    viewModel.updateAnswer("$currentAnswer $recognizedText".trim())
                }
            },
            onSpeechError = { error -> println("Voice Error: $error") }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                voiceManager.startListening()
            }
        }
    )

    // Объясняем, зачем микрофон, и только потом показываем системный запрос.
    // После выдачи разрешения запись начинается сразу — второе нажатие не нужно.
    var showMicRationale by remember { mutableStateOf(false) }
    val activity = context as? android.app.Activity
    val requestVoice: () -> Unit = {
        when {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED -> voiceManager.startListening()

            activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) ==
                true -> showMicRationale = true

            else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    if (showMicRationale) {
        AlertDialog(
            onDismissRequest = { showMicRationale = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Доступ к микрофону") },
            text = {
                Text(
                    text = androidx.compose.ui.res.stringResource(
                        ru.ritg.assessmentritg.R.string.mic_permission_rationale
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMicRationale = false
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                ) {
                    Text("Разрешить", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMicRationale = false }) {
                    Text("Не сейчас", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    var showDialogLog by remember { mutableStateOf(false) }
    val dialogLogs by viewModel.dialogLogs.collectAsState()

    if (showDialogLog) {
        ru.ritg.assessmentritg.ui.components.DialogLogDialog(
            title = "Журнал диалога",
            subtitle = state.disciplineTitle.ifBlank { "Аттестация" },
            logs = dialogLogs,
            onDismiss = {
                showDialogLog = false
                viewModel.clearDialogLog()
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { voiceManager.destroy() }
    }

    var showExitConfirmation by remember { mutableStateOf(false) }

    BackHandler(
        enabled = !state.isLoading && !state.isFinished && state.questions.isNotEmpty()
    ) {
        if (!state.isChecking) {
            showExitConfirmation = true
        }
    }

    if (showExitConfirmation) {
        AlertDialog(
            onDismissRequest = { showExitConfirmation = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Завершить аттестацию?") },
            text = {
                Text(
                    "Ответы сохранятся, результат будет рассчитан сразу. " +
                        "Вернуться к вопросам после завершения нельзя.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirmation = false
                        viewModel.finishExam()
                    }
                ) {
                    Text("Завершить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirmation = false }) {
                    Text("Продолжить")
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        when {
            state.isLoading -> LoadingView()

        state.isFinished -> ResultView(
            state = state,
            onFinish = onFinish,
            onOpenDialogLog = {
                viewModel.loadDialogLog()
                showDialogLog = true
            }
        )

        state.isChecking -> CheckingView(
            checkedCount = state.checkedCount,
            totalToCheck = state.totalToCheck
        )

        state.questions.isEmpty() -> EmptyQuestionsView(onFinish = onFinish)

        else -> {
            val currentQuestion = state.questions.getOrNull(state.currentQuestionIndex)
            val currentAnswer = currentQuestion?.let { state.answers[it.id] } ?: ""
            val answeredCount = state.answers.count { it.value.isNotBlank() }
            val isLastQuestion = state.currentQuestionIndex == state.questions.lastIndex

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 20.dp)
            ) {
                ExamHeader(
                    title = state.disciplineTitle.ifBlank { "Аттестация" },
                    questionIndex = state.currentQuestionIndex,
                    totalQuestions = state.questions.size,
                    timeLeftSeconds = state.timeLeftSeconds,
                    answeredCount = answeredCount
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    QuestionCard(
                        index = state.currentQuestionIndex + 1,
                        text = currentQuestion?.text ?: "",
                        maxScore = currentQuestion?.maxScore ?: 1,
                        onSpeak = { currentQuestion?.let { voiceManager.speak(it.text) } }
                    )

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = "Ваш ответ",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                    Spacer(Modifier.height(6.dp))

                    AnswerField(
                        answer = currentAnswer,
                        onAnswerChange = { viewModel.updateAnswer(it) }
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = requestVoice,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Ответить голосом",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        TextButton(
                            onClick = viewModel::skipQuestion,
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text(
                                text = "Пропустить",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Text(
                        text = "Ответы проверит сервер после завершения аттестации. " +
                            "Вопрос можно пропустить и вернуться к нему позже.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(16.dp))
                }

                QuestionNavigator(
                    state = state,
                    listState = listState,
                    onSelect = viewModel::goToQuestion,
                    onFinishClick = { showExitConfirmation = true }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandPrimaryButton(
                        text = if (isLastQuestion) {
                            "Отправить и завершить"
                        } else {
                            "Отправить и далее"
                        },
                        onClick = {
                            if (isLastQuestion) {
                                viewModel.finishExam()
                            } else {
                                viewModel.nextQuestion()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
}

@Composable
private fun LoadingView() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun EmptyQuestionsView(onFinish: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        BrandSectionEyebrow("Аттестация")
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Вопросы не добавлены",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Администратор ещё не наполнил банк вопросов для этой аттестации.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        BrandPrimaryButton(text = "Вернуться к аттестациям", onClick = onFinish)
    }
}

@Composable
private fun CheckingView(checkedCount: Int, totalToCheck: Int) {
    val progress = if (totalToCheck > 0) checkedCount.toFloat() / totalToCheck else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
        Text(
            text = "Сервер проверяет ответы",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Проверено $checkedCount из $totalToCheck ответов",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun ResultView(
    state: ExamState,
    onFinish: () -> Unit,
    onOpenDialogLog: () -> Unit
) {
    val score = state.score ?: 0
    val grade = Grading.gradeFor(score)
    val skippedCount = state.skippedQuestionIds.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(28.dp))

        Icon(
            imageVector = Icons.Filled.Verified,
            contentDescription = null,
            tint = if (state.needsReview) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.size(64.dp)
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = "Аттестация завершена",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(8.dp))

        if (state.needsReview) {
            // Баллы не подтверждены сервером: оценку не показываем.
            Text(
                text = "Ожидает проверки",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (state.isOffline) {
                    "Нет связи с сервером: попытка сохранена на устройстве и будет отправлена " +
                        "при следующем запуске."
                } else {
                    "Сервер ещё не вернул баллы. Результат появится после проверки."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                text = "Итоговый балл: $score%",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Уровень ${state.gradeCode ?: grade.shortLabel} · ${grade.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (state.earnedPoints != null && state.maxPoints != null && state.maxPoints!! > 0.0) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Баллы: ${state.earnedPoints} из ${state.maxPoints} (рассчитано сервером)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Отвечено ${state.answers.count { it.value.isNotBlank() }} из ${state.questions.size} вопросов" +
                if (skippedCount > 0) " · пропущено: $skippedCount" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        state.errorMessage?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        }

        if (state.results.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            BrandSectionEyebrow(
                text = "Разбор ответов",
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Комментарии по вопросам пришли с сервера.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))

            BrandCard {
                state.results.forEachIndexed { index, result ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Вопрос ${index + 1}" +
                                if (result.skipped) " · пропущен" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            text = "${result.score}/${result.maxScore}",
                            color = if (result.score > 0) {
                                gradeColor(Grade.A)
                            } else {
                                gradeColor(Grade.D)
                            }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = result.feedback.ifBlank { "Комментарий не сохранён" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (!state.needsReview && state.results.isEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Разбор по вопросам сервер не прислал — итоговый балл показан выше.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(22.dp))

        Surface(
            onClick = onOpenDialogLog,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        ) {
            Text(
                text = "Журнал диалога",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }

        Spacer(Modifier.height(26.dp))

        BrandPrimaryButton(
            text = "Вернуться к списку",
            onClick = onFinish
        )

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ExamHeader(
    title: String,
    questionIndex: Int,
    totalQuestions: Int,
    timeLeftSeconds: Int,
    answeredCount: Int
) {
    val urgent = timeLeftSeconds <= 60
    val minutes = timeLeftSeconds / 60
    val seconds = timeLeftSeconds % 60
    val accent = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Column(modifier = Modifier.padding(top = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                BrandSectionEyebrow("Вопрос ${questionIndex + 1} из $totalQuestions")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(shape = CircleShape, color = accent.copy(alpha = 0.12f)) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Timer,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = String.format("%02d:%02d", minutes, seconds),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { (questionIndex + 1).toFloat() / totalQuestions.coerceAtLeast(1) },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outlineVariant
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Отвечено $answeredCount из $totalQuestions",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun QuestionCard(
    index: Int,
    text: String,
    maxScore: Int,
    onSpeak: () -> Unit
) {
    BrandCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.HelpOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Surface(
                onClick = onSpeak,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Озвучить",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Вопрос $index · до $maxScore балл.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AnswerField(
    answer: String,
    onAnswerChange: (String) -> Unit
) {
    OutlinedTextField(
        value = answer,
        onValueChange = onAnswerChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 132.dp),
        placeholder = {
            Text(
                text = "Введите ответ или продиктуйте его",
                style = MaterialTheme.typography.bodySmall
            )
        },
        minLines = 4,
        shape = RoundedCornerShape(16.dp),
        colors = brandFieldColors()
    )
}

@Composable
private fun QuestionNavigator(
    state: ExamState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onSelect: (Int) -> Unit,
    onFinishClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandSectionEyebrow("Навигация по тесту", Modifier.weight(1f))
                Text(
                    text = "${state.currentQuestionIndex + 1} / ${state.questions.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(10.dp))

            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(state.questions) { index, question ->
                    val isSelected = index == state.currentQuestionIndex
                    val isAnswered = !state.answers[question.id].isNullOrBlank()
                    val isSkipped = state.skippedQuestionIds.contains(question.id) && !isAnswered

                    val borderColor = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isSkipped -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        isAnswered -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        else -> MaterialTheme.colorScheme.outline
                    }
                    val containerColor = when {
                        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        isSkipped -> MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
                        isAnswered -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                        else -> MaterialTheme.colorScheme.surface
                    }
                    val textColor = when {
                        isSelected || isAnswered -> MaterialTheme.colorScheme.primary
                        isSkipped -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(containerColor)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = borderColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelect(index) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = textColor
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = "Синий контур — текущий вопрос, заливка — ответ сохранён, " +
                    "красный — вопрос пропущен.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextButton(
                onClick = onFinishClick,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(0.dp)
            ) {
                Text(
                    text = "Завершить аттестацию досрочно",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
