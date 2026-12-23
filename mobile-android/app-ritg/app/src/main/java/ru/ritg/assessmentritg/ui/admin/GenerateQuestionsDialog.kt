package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ritg.assessmentritg.data.local.AssessmentEntity
import ru.ritg.assessmentritg.data.local.SubjectCard
import ru.ritg.assessmentritg.data.model.GenerationJob
import ru.ritg.assessmentritg.ui.viewmodels.AdminViewModel

/**
 * Диалог запуска генерации и просмотра её прогресса.
 *
 * Генерация выполняется на сервере: сервер отвечает 202 и `jobId`, а диалог лишь
 * показывает прогресс из [AdminViewModel.generationStates]. Закрытие диалога
 * (`onClose`) не отменяет задание — опрос продолжается в ViewModel.
 */
@Composable
fun GenerateQuestionsDialog(
    subject: SubjectCard,
    assessment: AssessmentEntity,
    viewModel: AdminViewModel,
    onClose: () -> Unit
) {
    val states by viewModel.generationStates.collectAsState()
    val job = states[assessment.id]
    var count by remember(assessment.id) {
        mutableStateOf((assessment.questionsCount.takeIf { it > 0 } ?: 10).toString())
    }
    val isActive = job?.isActive == true

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Генерация вопросов") },
        text = {
            Column {
                Text(
                    text = "Вопросы создаёт облачная модель на сервере по материалам, " +
                        "прикреплённым к выбранному тесту «${assessment.title}».",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = count,
                    onValueChange = { value -> count = value.filter { it.isDigit() }.take(3) },
                    label = { Text("Сколько вопросов создать") },
                    singleLine = true,
                    enabled = !isActive,
                    modifier = Modifier.fillMaxWidth()
                )

                if (job?.isActive == true) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { viewModel.cancelGeneration(subject.subjectId, assessment.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Отменить генерацию")
                    }
                }

                when {
                    job != null && job.isActive -> GenerationProgressBlock(job)

                    job != null && job.isDone -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = job.doneMessage(),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    job != null && job.isFailed -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = job.error ?: "Не удалось сгенерировать вопросы",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    job != null && job.isCancelled -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Генерация отменена. Уже создано вопросов: ${job.created}.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.generateQuestions(
                        subjectId = subject.subjectId,
                        assessmentId = assessment.id,
                        count = count.toIntOrNull() ?: 0
                    )
                },
                enabled = !isActive && (count.toIntOrNull() ?: 0) > 0
            ) {
                Text("Сгенерировать")
            }
        },
        dismissButton = {
            // «Свернуть» — диалог скрывается, но задание на сервере продолжается.
            TextButton(onClick = onClose) {
                Text(if (isActive) "Свернуть" else "Закрыть")
            }
        }
    )
}

/** Прогресс-бар по `created / requested`; пока счётчик не сдвинулся — неопределённый. */
@Composable
private fun GenerationProgressBlock(job: GenerationJob) {
    val progress = job.progress
    Column {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = job.progressLabel(),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        if (progress == null) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
            )
        } else {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Генерация идёт на сервере: диалог можно закрыть, прогресс сохранится " +
                "и появится на вкладке «Вопросы».",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Обрыв связи не считается ошибкой: задание продолжает считаться на сервере.
        job.connectionHint()?.let { hint ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = hint,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
