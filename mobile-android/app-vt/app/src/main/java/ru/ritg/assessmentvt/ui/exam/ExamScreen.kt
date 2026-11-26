package ru.ritg.assessmentvt.ui.exam

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentvt.ui.theme.*
import ru.ritg.assessmentvt.ui.viewmodels.ExamViewModel
import ru.ritg.assessmentvt.utils.VoiceManager

@Composable
fun ExamScreen(
    disciplineId: String,
    onFinish: () -> Unit,
    viewModel: ExamViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val evaluation by viewModel.evaluationState.collectAsState()
    val isEvaluating by viewModel.isEvaluating.collectAsState()

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.loadExam(disciplineId)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                // Разрешение получено, можно слушать (логику можно улучшить)
            }
        }
    )

    val voiceManager = remember {
        VoiceManager(
            context = context,
            onSpeechResult = { recognizedText ->
                val currentQ = state.questions.getOrNull(state.currentQuestionIndex)
                if (currentQ != null) {
                    val currentAns = state.answers[currentQ.id] ?: ""
                    viewModel.updateAnswer("$currentAns $recognizedText".trim())
                }
            },
            onSpeechError = { error -> println("Voice Error: $error") }
        )
    }

    DisposableEffect(Unit) {
        onDispose { voiceManager.destroy() }
    }

    // ЭКРАН РЕЗУЛЬТАТОВ
    if (state.isFinished) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackgroundGray)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Тест завершен!", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextPrimary)

            Spacer(modifier = Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .size(150.dp)
                    .clip(CircleShape)
                    .background(PrimaryBlue),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${state.score}%", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Результат", fontSize = 14.sp, color = Color.White.copy(alpha = 0.8f))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Вы ответили на ${state.answers.size} из ${state.questions.size} вопросов",
                fontSize = 16.sp,
                color = TextSecondary
            )

            Spacer(modifier = Modifier.height(48.dp))

            Button(
                onClick = onFinish,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Вернуться к дисциплинам", fontSize = 16.sp)
            }
        }
        return
    }

    // ОСНОВНОЙ ЭКРАН ТЕСТА
    val currentQuestion = state.questions.getOrNull(state.currentQuestionIndex)
    val currentAnswer = currentQuestion?.let { state.answers[it.id] } ?: ""

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundGray)
            .padding(16.dp)
    ) {
        // Шапка с таймером
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Закрыть", color = PrimaryBlue, modifier = Modifier.clickable { onFinish() })
            Text("Тестирование программ...", fontWeight = FontWeight.Bold, fontSize = 16.sp)

            val minutes = state.timeLeftSeconds / 60
            val seconds = state.timeLeftSeconds % 60
            Surface(color = SecondaryLight, shape = RoundedCornerShape(16.dp)) {
                Text(
                    text = String.format("%02d:%02d", minutes, seconds),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = PrimaryBlue,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Карточка вопроса
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceWhite),
            shape = RoundedCornerShape(12.dp),
            elevation = CardDefaults.cardElevation(2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Вопрос ${state.currentQuestionIndex + 1}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Пока нет ответа", fontSize = 12.sp, color = TextSecondary)
                Spacer(modifier = Modifier.height(16.dp))

                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = currentQuestion?.text ?: "Загрузка...",
                        modifier = Modifier.weight(1f),
                        fontSize = 16.sp
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Озвучить",
                        tint = PrimaryBlue,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable { currentQuestion?.let { voiceManager.speak(it.text) } }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text("Введите ваш ответ (текстом или голосом):", fontSize = 12.sp, color = TextSecondary)

                OutlinedTextField(
                    value = currentAnswer,
                    onValueChange = { viewModel.updateAnswer(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrimaryBlue,
                        unfocusedBorderColor = BorderGray
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                voiceManager.startListening()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Голосовой ввод", fontSize = 12.sp)
                    }

                    // Кнопка "Проверить ответ" с индикатором загрузки
                    OutlinedButton(
                        onClick = { viewModel.checkCurrentAnswer() },
                        shape = RoundedCornerShape(8.dp),
                        enabled = !isEvaluating && currentAnswer.isNotBlank()
                    ) {
                        if (isEvaluating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = PrimaryBlue,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isEvaluating) "Проверка..." else "Проверить ответ", fontSize = 12.sp)
                    }
                }

                // БЛОК С ОТВЕТОМ ИИ (появляется после проверки)
                evaluation?.let { result ->
                    Spacer(modifier = Modifier.height(12.dp))
                    val isCorrect = result.score > 0
                    val color = if (isCorrect) GreenSuccess else Color.Red

                    Surface(
                        color = color.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, color)
                    ) {
                        Column(modifier = Modifier.padding(12.dp).fillMaxWidth()) {
                            Text(
                                text = "Результат ИИ: ${result.score}/${result.maxScore}",
                                color = color,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = result.feedback,
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Кнопки навигации
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { viewModel.skipQuestion() }) {
                Text("Пропустить", color = TextSecondary)
            }
            Button(
                onClick = { viewModel.nextQuestion() },
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.width(180.dp)
            ) {
                Text("Следующая страница")
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Навигация по вопросам
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceWhite),
            shape = RoundedCornerShape(12.dp),
            elevation = CardDefaults.cardElevation(2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Навигация по тесту", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.questions.forEachIndexed { index, _ ->
                        val isSelected = index == state.currentQuestionIndex
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) PrimaryBlue else BorderGray,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .background(
                                    color = if (isSelected) SecondaryLight else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { viewModel.goToQuestion(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${index + 1}",
                                color = if (isSelected) PrimaryBlue else TextPrimary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    onClick = { viewModel.finishExam() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Закончить попытку...", color = TextSecondary)
                }
            }
        }
    }
}