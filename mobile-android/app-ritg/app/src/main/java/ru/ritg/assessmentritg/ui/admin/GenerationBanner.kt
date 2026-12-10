package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.BorderStroke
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
    onDismiss: () -> Unit
) {
    val accent = when {
        job.isFailed -> MaterialTheme.colorScheme.error
        job.isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = accent.copy(alpha = 0.08f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        job.isFailed -> "Генерация не удалась"
                        job.isActive -> "Генерация: ${job.created} из ${job.requested}"
                        else -> job.doneMessage()
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent
                )
                if (job.isActive) {
                    val progress = job.progress
                    Spacer(modifier = Modifier.height(6.dp))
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (job.isFailed) {
                    Text(
                        text = job.error ?: "Ошибка сервера",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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

/**
 * Нейтральная плашка с итогом генерации: показывается на любой вкладке, чтобы
 * сообщение «Готово: добавлено …» не терялось, если диалог уже закрыт.
 */
@Composable
fun GenerationNotice(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text("OK", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
