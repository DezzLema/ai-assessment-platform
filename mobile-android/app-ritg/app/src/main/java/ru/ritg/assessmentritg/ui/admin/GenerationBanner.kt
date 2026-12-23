package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ritg.assessmentritg.data.model.GenerationJob

/**
 * Компактный баннер генерации на вкладке «Вопросы».
 *
 * Виден и после закрытия диалога: показывает, сколько вопросов уже создано, и даёт
 * вернуться к диалогу. Задание живёт на сервере, поэтому баннер не влияет на генерацию.
 */
@Composable
fun GenerationBanner(
    job: GenerationJob,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onCancel: () -> Unit = {}
) {
    val container = when {
        job.isFailed -> MaterialTheme.colorScheme.errorContainer
        job.isActive -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when {
        job.isFailed -> MaterialTheme.colorScheme.onErrorContainer
        job.isActive -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = container,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        job.isFailed -> "Генерация не удалась"
                        job.isActive -> "Генерация: ${job.created} из ${job.requested}"
                        job.isCancelled -> "Генерация отменена · создано ${job.created}"
                        else -> job.doneMessage()
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = content
                )
                if (job.isActive) {
                    val progress = job.progress
                    Spacer(modifier = Modifier.height(4.dp))
                    if (progress == null) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                    }
                    // Мягкий статус вместо ошибки, пока связь с сервером нестабильна.
                    job.connectionHint()?.let { hint ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = hint,
                            fontSize = 11.sp,
                            color = content
                        )
                    }
                } else if (job.isFailed) {
                    Text(
                        text = job.error ?: "Ошибка сервера",
                        fontSize = 11.sp,
                        color = content
                    )
                }
            }
            if (job.isActive) {
                TextButton(onClick = onCancel) {
                    Text("Отменить", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            TextButton(onClick = onOpen) {
                Text(if (job.isActive) "Показать" else "Подробнее", fontSize = 11.sp)
            }
            // Активное задание нельзя «спрятать»: иначе опрос остался бы без индикатора.
            if (!job.isActive) {
                TextButton(onClick = onDismiss) {
                    Text("Скрыть", fontSize = 11.sp)
                }
            }
        }
    }
}
