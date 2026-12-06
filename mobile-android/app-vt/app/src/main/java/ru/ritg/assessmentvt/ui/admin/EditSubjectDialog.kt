package ru.ritg.assessmentvt.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import ru.ritg.assessmentvt.data.local.SubjectCard
import ru.ritg.assessmentvt.utils.deadlineInput

@Composable
fun EditSubjectDialog(
    subject: SubjectCard,
    onSave: (SubjectCard, String, String, String, Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(subject.subjectId) { mutableStateOf(subject.title) }
    var description by remember(subject.subjectId) { mutableStateOf(subject.description.orEmpty()) }
    var deadline by remember(subject.subjectId) {
        mutableStateOf(deadlineInput(subject.availableUntil))
    }
    var timeLimit by remember(subject.subjectId) {
        mutableStateOf(subject.durationMinutes.toString())
    }
    var questionsCount by remember(subject.subjectId) {
        mutableStateOf(subject.questionsCount.toString())
    }

    val canSave = title.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редактировать тест") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название теста") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Описание") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = deadline,
                    onValueChange = { deadline = it },
                    label = { Text("Дедлайн (ДД.ММ.ГГГГ)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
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
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = questionsCount,
                        onValueChange = { questionsCount = it.filter { char -> char.isDigit() } },
                        label = { Text("Вопросов") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "В тест попадёт столько случайных вопросов из банка предмета",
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
                        subject,
                        title.trim(),
                        description.trim(),
                        deadline.trim(),
                        timeLimit.toIntOrNull()?.coerceAtLeast(1) ?: subject.durationMinutes,
                        questionsCount.toIntOrNull()?.coerceAtLeast(1) ?: subject.questionsCount
                    )
                }
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
