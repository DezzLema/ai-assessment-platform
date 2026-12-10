package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.ui.components.brandFieldColors
import ru.ritg.assessmentritg.ui.viewmodels.AdminViewModel
import ru.ritg.assessmentritg.ui.viewmodels.QuestionGenerationState

@Composable
fun GenerateQuestionsDialog(
    subject: SubjectEntity,
    viewModel: AdminViewModel,
    onClose: () -> Unit
) {
    val state by viewModel.generationState.collectAsState()
    val modelTitle by viewModel.generationModelTitle.collectAsState()
    var count by remember(subject.id) {
        mutableStateOf((subject.questionsCount.takeIf { it > 0 } ?: 10).toString())
    }
    val isLoading = state is QuestionGenerationState.Loading

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        title = { Text("Генерация вопросов", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text(
                    text = "Модель: $modelTitle",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Вопросы создаёт сервер (ai-agent) по прикреплённым материалам " +
                        "и сохраняет их в общий банк с ключевыми пунктами.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = count,
                    onValueChange = { value -> count = value.filter { it.isDigit() }.take(3) },
                    label = { Text("Сколько вопросов создать") },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )

                when (val currentState = state) {
                    is QuestionGenerationState.Loading -> {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Генерация…",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is QuestionGenerationState.Success -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Готово: добавлено ${currentState.count} вопросов",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    is QuestionGenerationState.Error -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = currentState.message,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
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
                        subjectId = subject.id,
                        count = count.toIntOrNull() ?: 0
                    )
                },
                enabled = !isLoading && (count.toIntOrNull() ?: 0) > 0
            ) {
                Text("Сгенерировать", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) {
                Text("Закрыть", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
