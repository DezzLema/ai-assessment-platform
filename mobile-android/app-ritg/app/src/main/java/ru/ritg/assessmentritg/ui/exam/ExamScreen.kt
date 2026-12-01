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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import ru.ritg.assessmentritg.ui.components.Overline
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

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted -> /* Результат используется при следующем нажатии */ }
    )

    // Голосовой ввод читает актуальный снимок состояния, чтобы не терять ответы
    // при переходах между вопросами.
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
            shape = RoundedCornerShape(10.dp),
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

    when {
        state.isLoading -> LoadingView()

        state.isFinished -> ResultView(state = state, onFinish = onFinish)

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
                    .padding(horizontal = 16.dp)
            ) {
                ExamHeader(
                    title = state.disciplineTitle.ifBlank { "Аттестация" },
                    timeLeftSeconds = state.timeLeftSeconds,
                    answeredCount = answeredCount,
                    totalQuestions = state.questions.size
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

                    Spacer(Modifier.height(12.dp))

                    AnswerField(
                        answer = currentAnswer,
                        onAnswerChange = { viewModel.updateAnswer(it) }
                    )

                    Spacer(Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                voiceManager.startListening()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.tertiary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Голосовой ввод",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = "Ответы проверит ИИ после завершения аттестации. " +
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
                    TextButton(
                        onClick = viewModel::skipQuestion,
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text(
                            text = "Пропустить",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Button(
                        onClick = {
                            if (isLastQuestion) {
                                viewModel.finishExam()
                            } else {
                                viewModel.nextQuestion()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(
                            text = if (isLastQuestion) {
                                "Завершить аттестацию"
                            } else {
                                "Следующий вопрос"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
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
        CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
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
        Overline("Аттестация")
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
        Button(
            onClick = onFinish,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text("Вернуться к аттестациям", style = MaterialTheme.typography.labelLarge)
        }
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
        CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.height(24.dp))
        Text(
            text = "ИИ проверяет ответы",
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
                .height(3.dp),
            color = MaterialTheme.colorScheme.tertiary,
            trackColor = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun ResultView(state: ExamState, onFinish: () -> Unit) {
    val score = state.score ?: 0
    val grade = Grading.gradeFor(score)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Overline("Результат аттестации")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Аттестация завершена",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(Modifier.height(18.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Column(
                modifier = Modifier.padding(vertical = 24.dp, horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "$score%",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Уровень ${grade.shortLabel} · ${grade.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f)
                )
                Spacer(Modifier.height(14.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "Порог прохождения — ${Grading.PASS_SCORE}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = "Отвечено ${state.answers.count { it.value.isNotBlank() }} из ${state.questions.size} вопросов. " +
                "Ответы проверены ИИ.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (state.results.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            Overline("Разбор ответов")
            Spacer(Modifier.height(8.dp))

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
                            text = "Вопрос ${index + 1}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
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
                        text = result.feedback,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onFinish,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text("Вернуться к аттестациям", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ExamHeader(
    title: String,
    timeLeftSeconds: Int,
    answeredCount: Int,
    totalQuestions: Int
) {
    val urgent = timeLeftSeconds <= 60
    val minutes = timeLeftSeconds / 60
    val seconds = timeLeftSeconds % 60

    Column(modifier = Modifier.padding(top = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Overline("Аттестация")
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (urgent) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.outline
                    }
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Timer,
                        contentDescription = null,
                        tint = if (urgent) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = String.format("%02d:%02d", minutes, seconds),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (urgent) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Отвечено $answeredCount из $totalQuestions",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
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
            Overline("Вопрос $index", modifier = Modifier.weight(1f))
            Text(
                text = "до $maxScore балл.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onSpeak) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "Озвучить вопрос",
                    tint = MaterialTheme.colorScheme.tertiary
                )
            }
        }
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
        label = { Text("Ответ") },
        placeholder = {
            Text(
                text = "Введите ответ или продиктуйте его",
                style = MaterialTheme.typography.bodySmall
            )
        },
        minLines = 4,
        shape = RoundedCornerShape(6.dp),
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
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Overline("Навигация по вопросам", modifier = Modifier.weight(1f))
                Text(
                    text = "${state.currentQuestionIndex + 1} / ${state.questions.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))

            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(state.questions) { index, question ->
                    val isSelected = index == state.currentQuestionIndex
                    val isAnswered = !state.answers[question.id].isNullOrBlank()

                    val borderColor = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isAnswered -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.outline
                    }
                    val textColor = when {
                        isSelected -> MaterialTheme.colorScheme.onPrimary
                        isAnswered -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                            .background(
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Transparent
                                },
                                shape = RoundedCornerShape(6.dp)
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

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Золотой контур — вопрос уже отвечен, его можно изменить.",
                style = MaterialTheme.typography.labelSmall,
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
