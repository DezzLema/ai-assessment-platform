package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.ui.components.brandFieldColors

@Composable
fun EditSubjectDialog(
    subject: SubjectEntity,
    onSave: (SubjectEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(subject.id) { mutableStateOf(subject.title) }
    var description by remember(subject.id) { mutableStateOf(subject.description) }
    var deadline by remember(subject.id) { mutableStateOf(subject.deadline) }
    var availableFrom by remember(subject.id) { mutableStateOf(subject.availableFrom) }
    var timeLimit by remember(subject.id) { mutableStateOf(subject.timeLimitMinutes.toString()) }
    var questionsCount by remember(subject.id) { mutableStateOf(subject.questionsCount.toString()) }

    val canSave = title.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        title = { Text("Редактировать аттестацию", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название аттестации") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Описание") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = deadline,
                    onValueChange = { deadline = it },
                    label = { Text("Срок прохождения (ДД.ММ.ГГГГ)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = availableFrom,
                    onValueChange = { availableFrom = it },
                    label = { Text("Доступ с (ДД.ММ.ГГГГ)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Дата «доступ с» уходит на сервер: до неё сотрудник не сможет начать аттестацию. " +
                        "Пустое поле — доступ без ограничения.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = timeLimit,
                        onValueChange = { timeLimit = it.filter { char -> char.isDigit() } },
                        label = { Text("Время (мин)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = brandFieldColors()
                    )
                    OutlinedTextField(
                        value = questionsCount,
                        onValueChange = { questionsCount = it.filter { char -> char.isDigit() } },
                        label = { Text("Вопросов") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = brandFieldColors()
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "0 вопросов — использовать все добавленные вопросы",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        subject.copy(
                            title = title.trim(),
                            description = description.trim(),
                            deadline = deadline.trim(),
                            availableFrom = availableFrom.trim(),
                            timeLimitMinutes = timeLimit.toIntOrNull()?.coerceAtLeast(1)
                                ?: subject.timeLimitMinutes,
                            questionsCount = questionsCount.toIntOrNull()?.coerceAtLeast(0)
                                ?: subject.questionsCount
                        )
                    )
                }
            ) {
                Text("Сохранить", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
