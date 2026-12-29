package ru.ritg.assessmentvt.ui.disciplines

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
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
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentvt.ui.components.MaterialRow
import ru.ritg.assessmentvt.utils.formatDate
import ru.ritg.assessmentvt.utils.formatFileSize
import ru.ritg.assessmentvt.utils.materialTypeLabel
import ru.ritg.assessmentvt.utils.openMaterial

@OptIn(ExperimentalMaterial3Api::class)
// Экран дисциплины: описание, материалы, условия теста и запуск.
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
    val deadlinePassed = successState?.assessment?.availableUntil
        ?.let { it < System.currentTimeMillis() } ?: false
    val canStart = successState != null && !deadlinePassed && successState.questionsToPass > 0
    val startButtonText = when {
        successState == null -> "Начать тестирование"
        successState.questionsToPass == 0 -> "Вопросы не добавлены"
        deadlinePassed -> "Срок сдачи истёк"
        else -> "Начать тестирование"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("О дисциплине", fontWeight = FontWeight.Bold) },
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(16.dp)
            ) {
                Button(
                    onClick = onStartTest,
                    enabled = canStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        startButtonText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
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
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = { viewModel.load(disciplineId) }) {
                        Text("Повторить")
                    }
                }
            }

            is DisciplineDetailUiState.Success -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = currentState.subjectTitle,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = currentState.subjectDescription
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "Описание не добавлено",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(16.dp))

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                InfoItem(
                                    title = "Лимит времени",
                                    value = "${currentState.assessment.durationMinutes} мин"
                                )
                                InfoItem(
                                    title = "Вопросов",
                                    value = if (currentState.questionsToPass == 0) {
                                        "нет"
                                    } else {
                                        currentState.questionsToPass.toString()
                                    }
                                )
                                InfoItem(
                                    title = "Лучший балл",
                                    value = currentState.bestScore?.let { "$it%" } ?: "—"
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = currentState.assessment.availableUntil?.let {
                                    "Срок сдачи до: ${formatDate(it)}"
                                } ?: "Срок сдачи не установлен",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (deadlinePassed) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Срок сдачи истёк — тестирование недоступно",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(
                        text = "Материалы для подготовки",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    if (currentState.materials.isEmpty()) {
                        Text(
                            text = "Материалы не загружены",
                            fontSize = 14.sp,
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
                        }
                    }

                    materialError?.let { message ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = message,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

// Пара подпись-значение в карточке условий.
@Composable
fun InfoItem(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}
