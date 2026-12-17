package ru.ritg.assessmentvt.ui.exam

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentvt.data.repository.ExamMessages
import ru.ritg.assessmentvt.ui.viewmodels.ExamViewModel
import ru.ritg.assessmentvt.utils.VoiceManager
import ru.ritg.assessmentvt.utils.formatScore

@Composable
fun ExamScreen(
    disciplineId: String,
    onFinish: () -> Unit,
    viewModel: ExamViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    val context = LocalContext.current
    val isDarkTheme = androidx.compose.foundation.isSystemInDarkTheme()

    // --- ЦВЕТА ---
    val backgroundColor = if (isDarkTheme) MaterialTheme.colorScheme.background else Color(0xFFF5F5F5)
    val cardBackgroundColor = if (isDarkTheme) MaterialTheme.colorScheme.surfaceVariant else Color(0xFFF0F4F8)
    val textColor = if (isDarkTheme) MaterialTheme.colorScheme.onSurface else Color.Black
    val textSecondaryColor = if (isDarkTheme) MaterialTheme.colorScheme.onSurfaceVariant else Color.Gray
    val borderColor = if (isDarkTheme) MaterialTheme.colorScheme.outline else Color(0xFFE0E0E0)

    // Синие акценты
    val primaryBlue = if (isDarkTheme) Color(0xFF1E88E5) else Color(0xFF1565C0)
    val timerBgColor = if (isDarkTheme) Color(0xFF1E88E5).copy(alpha = 0.2f) else Color(0xFFE3F2FD)
    val timerTextColor = if (isDarkTheme) Color(0xFF90CAF9) else Color(0xFF1565C0)

    // Для автоскролла навигации к текущему вопросу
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
                val currentQ = snapshot.questions.getOrNull(snapshot.currentQuestionIndex)
                if (currentQ != null) {
                    val currentAns = snapshot.answers[currentQ.id] ?: ""
                    viewModel.updateAnswer("$currentAns $recognizedText".trim())
                }
            },
            onSpeechError = { error -> println("Voice Error: $error") }
        )
    }

    DisposableEffect(Unit) {
        onDispose { voiceManager.destroy() }
    }

    // Разрешение на микрофон: сначала объясняем, зачем оно, затем системный запрос.
    // Как только доступ выдан — сразу начинаем запись, второе нажатие не нужно.
    var showMicRationale by remember { mutableStateOf(false) }
    val activity = context as? android.app.Activity
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                voiceManager.startListening()
            }
        }
    )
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
            title = { Text("Доступ к микрофону") },
            text = {
                Text(androidx.compose.ui.res.stringResource(ru.ritg.assessmentvt.R.string.mic_permission_rationale))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMicRationale = false
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                ) {
                    Text("Разрешить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMicRationale = false }) { Text("Не сейчас") }
            }
        )
    }

    var showDialogLog by remember { mutableStateOf(false) }
    val dialogLog by viewModel.dialogLog.collectAsState()

    if (showDialogLog) {
        ru.ritg.assessmentvt.ui.components.DialogLogDialog(
            title = "Журнал диалога",
            subtitle = state.disciplineTitle.ifBlank { "Попытка" },
            messages = dialogLog,
            onDismiss = {
                showDialogLog = false
                viewModel.clearDialogLog()
            }
        )
    }

    var showExitConfirmation by remember { mutableStateOf(false) }

    // Не даём выйти из активного теста через системный «назад»:
    // выход возможен только через завершение попытки.
    BackHandler(enabled = !state.isLoading && !state.isFinished && state.questions.isNotEmpty()) {
        if (!state.isChecking) {
            showExitConfirmation = true
        }
    }

    if (showExitConfirmation) {
        AlertDialog(
            onDismissRequest = { showExitConfirmation = false },
            title = { Text("Завершить тестирование?") },
            text = {
                Text(
                    "Если выйти сейчас, текущая попытка будет завершена: ответы сохранятся, " +
                        "а результат засчитается."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirmation = false
                        viewModel.finishExam()
                    }
                ) {
                    Text("Закончить тестирование")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirmation = false }) {
                    Text("Остаться")
                }
            }
        )
    }

    if (state.isLoading) {
        Box(
            modifier = Modifier.fillMaxSize().background(backgroundColor),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = primaryBlue)
        }
        return
    }

    val startError = state.errorMessage
    if (startError != null && !state.isFinished) {
        Column(
            modifier = Modifier.fillMaxSize().background(backgroundColor).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = startError,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryBlue),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Вернуться к дисциплинам", fontSize = 16.sp, color = Color.White)
            }
        }
        return
    }

    if (state.questions.isEmpty() && !state.isFinished) {
        Column(
            modifier = Modifier.fillMaxSize().background(backgroundColor).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = ExamMessages.EMPTY_BANK,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryBlue),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Вернуться к дисциплинам", fontSize = 16.sp, color = Color.White)
            }
        }
        return
    }

    if (state.isChecking) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(color = primaryBlue)
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Сервер проверяет ответы…",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Проверено ${state.checkedCount} из ${state.totalToCheck} ответов",
                fontSize = 14.sp,
                color = textSecondaryColor,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            val progress = if (state.totalToCheck > 0) {
                state.checkedCount.toFloat() / state.totalToCheck
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = primaryBlue,
                trackColor = borderColor
            )
        }
        return
    }

    if (state.isFinished) {
        // Экран результатов
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("Тест завершен!", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = textColor)
            Spacer(modifier = Modifier.height(20.dp))
            Box(
                modifier = Modifier.size(140.dp).clip(CircleShape).background(
                    if (state.needsReview) MaterialTheme.colorScheme.tertiary else primaryBlue
                ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (state.needsReview) "—" else "${state.score}%",
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = if (state.needsReview) "Ожидает проверки" else "Результат",
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Вы ответили на ${state.answers.count { it.value.isNotBlank() }} из ${state.questions.size} вопросов",
                fontSize = 14.sp,
                color = textSecondaryColor,
                textAlign = TextAlign.Center
            )
            Text(
                text = when {
                    state.needsReview ->
                        "Баллы появятся, когда сервер проверит ответы. Пока попытка «ожидает проверки»."

                    state.gradeCode != null ->
                        "Оценка: ${state.gradeCode} · результат рассчитан сервером"

                    else -> "Результат рассчитан сервером"
                },
                fontSize = 12.sp,
                color = textSecondaryColor,
                textAlign = TextAlign.Center
            )

            if (state.earnedPoints != null && state.maxPoints != null && state.maxPoints!! > 0.0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Баллы: ${formatScore(state.earnedPoints!!)} из ${formatScore(state.maxPoints!!)}",
                    fontSize = 12.sp,
                    color = textSecondaryColor
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    viewModel.loadDialogLog(state.attemptId)
                    showDialogLog = true
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, primaryBlue),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = primaryBlue)
            ) {
                Text("Журнал диалога", fontSize = 14.sp)
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = viewModel::refreshResult,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, primaryBlue),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = primaryBlue)
            ) {
                Text("Обновить результат с сервера", fontSize = 13.sp)
            }

            state.errorMessage?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }

            if (state.results.isNotEmpty()) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Разбор ответов",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Комментарии по вопросам и итоговый балл приходят с сервера: " +
                        "ответы проверяет облачная модель.",
                    fontSize = 11.sp,
                    color = textSecondaryColor,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                state.results.forEachIndexed { index, result ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = cardBackgroundColor),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, borderColor)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Вопрос ${index + 1}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = textColor
                                )
                                Text(
                                    text = "${formatScore(result.score)}/${result.maxScore}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (result.score > 0) Color(0xFF2E7D32) else Color(0xFFC62828)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = result.feedback,
                                fontSize = 12.sp,
                                color = textSecondaryColor
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryBlue),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Вернуться к дисциплинам", fontSize = 16.sp, color = Color.White)
            }
        }
        return
    }

    val currentQuestion = state.questions.getOrNull(state.currentQuestionIndex)
    val currentAnswer = currentQuestion?.let { state.answers[it.id] } ?: ""

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .padding(16.dp)
    ) {
        // --- ШАПКА ---
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.disciplineTitle.ifBlank { "Тестирование" },
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            val minutes = state.timeLeftSeconds / 60
            val seconds = state.timeLeftSeconds % 60
            // Таймер
            Surface(
                color = timerBgColor,
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = String.format("%02d:%02d", minutes, seconds),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = timerTextColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }

        // --- ПРОКРУЧИВАЕМАЯ ЧАСТЬ: ВОПРОС И ОТВЕТ ---
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            // --- ВЕРХНЯЯ КАРТОЧКА ---
            Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = cardBackgroundColor),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, borderColor)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Вопрос ${state.currentQuestionIndex + 1}", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = textColor)
                }
                Text(
                    text = if (currentAnswer.isBlank()) "Пока нет ответа" else "Ответ введён",
                    fontSize = 12.sp,
                    color = textSecondaryColor
                )
                Text(
                    text = "Максимальный балл: ${currentQuestion?.maxScore ?: 1}",
                    fontSize = 12.sp,
                    color = textSecondaryColor
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // --- НИЖНЯЯ КАРТОЧКА ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = cardBackgroundColor),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(2.dp, primaryBlue)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = currentQuestion?.text ?: "Загрузка...",
                        modifier = Modifier.weight(1f),
                        fontSize = 16.sp,
                        color = textColor
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Озвучить",
                        tint = primaryBlue,
                        modifier = Modifier.padding(start = 8.dp).size(24.dp).clickable { currentQuestion?.let { voiceManager.speak(it.text) } }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text("Введите ваш ответ (текстом или голосом):", fontSize = 12.sp, color = textSecondaryColor)

                OutlinedTextField(
                    value = currentAnswer,
                    onValueChange = { viewModel.updateAnswer(it) },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    shape = RoundedCornerShape(4.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = borderColor,
                        unfocusedBorderColor = borderColor,
                        focusedContainerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.White,
                        unfocusedContainerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.White,
                        focusedTextColor = textColor,
                        unfocusedTextColor = textColor
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Ответы проверит облачная модель на сервере после завершения теста",
                    fontSize = 11.sp,
                    color = textSecondaryColor
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = requestVoice,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, primaryBlue),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = primaryBlue),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Голосовой ввод", fontSize = 13.sp, textAlign = TextAlign.Center)
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Кнопки навигации
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { viewModel.skipQuestion() },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Пропустить", color = primaryBlue, fontSize = 14.sp)
                    }

                    Button(
                        onClick = { viewModel.nextQuestion() },
                        colors = ButtonDefaults.buttonColors(containerColor = primaryBlue),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(
                            "Следующая страница",
                            color = Color.White,
                            fontSize = 14.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // --- НАВИГАЦИЯ ПО ТЕСТУ (СЛАЙДЕР) ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.White),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, borderColor)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0xFF00BCD4), RoundedCornerShape(2.dp))
                )
                Spacer(modifier = Modifier.height(12.dp))

                Text("Навигация по тесту", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = textColor)
                Spacer(modifier = Modifier.height(12.dp))

                // ИСПОЛЬЗУЕМ LazyRow ВМЕСТО Row
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(end = 16.dp), // Отступ справа, чтобы последний элемент не прилипал
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(state.questions) { index, _ ->
                        val isSelected = index == state.currentQuestionIndex
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) primaryBlue else borderColor,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .background(if (isDarkTheme) MaterialTheme.colorScheme.surfaceVariant else Color.White, RoundedCornerShape(8.dp))
                                .clickable { viewModel.goToQuestion(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${index + 1}",
                                color = textColor,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 18.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    onClick = { viewModel.finishExam() },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Закончить попытку...", color = primaryBlue, fontSize = 14.sp)
                }
            }
        }
    }
}