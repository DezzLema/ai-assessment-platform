package ru.ritg.assessmentvt.ui.exam

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    val context = LocalContext.current

    // Запуск загрузки вопросов при открытии экрана
    LaunchedEffect(Unit) {
        viewModel.loadExam(disciplineId)
    }

    // Обработка разрешения на микрофон
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                // Если разрешили, запускаем слушание
                // Здесь нам нужен доступ к voiceManager, поэтому мы вызовем его позже внутри UI
            }
        }
    )

    // Инициализация VoiceManager
    val voiceManager = remember {
        VoiceManager(
            context = context,
            onSpeechResult = { recognizedText ->
                // Когда речь распознана, добавляем текст к текущему ответу
                val currentQ = state.questions.getOrNull(state.currentQuestionIndex)
                if (currentQ != null) {
                    val currentAns = state.answers[currentQ.id] ?: ""
                    viewModel.updateAnswer("$currentAns $recognizedText".trim())
                }
            },
            onSpeechError = { error ->
                println("Voice Error: $error")
            }
        )
    }

    // Уничтожаем менеджер при закрытии экрана
    DisposableEffect(Unit) {
        onDispose {
            voiceManager.destroy()
        }
    }

    if (state.isFinished) {
        // Экран результатов
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackgroundGray)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Тест завершен!", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("Ваш результат: ${state.score}%", fontSize = 20.sp, color = PrimaryBlue)
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onFinish,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
            ) {
                Text("Вернуться к дисциплинам")
            }
        }
        return
    }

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
            // Таймер
            val minutes = state.timeLeftSeconds / 60
            val seconds = state.timeLeftSeconds % 60
            Surface(
                color = SecondaryLight,
                shape = RoundedCornerShape(16.dp)
            ) {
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

                // Текст вопроса и кнопка озвучки
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = currentQuestion?.text ?: "Загрузка...",
                        modifier = Modifier.weight(1f),
                        fontSize = 16.sp
                    )
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = "Озвучить",
                        tint = PrimaryBlue,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable {
                                currentQuestion?.let { voiceManager.speak(it.text) }
                            }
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
                    // Кнопка голосового ввода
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

                    OutlinedButton(
                        onClick = { /* TODO: Проверка ответа через ИИ */ },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Проверить ответ", fontSize = 12.sp)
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

        // Навигация по вопросам (1, 2, 3, 4)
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