package ru.ritg.assessmentritg.ui.admin.results

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.ritg.assessmentritg.data.local.DialogMessageEntity
import ru.ritg.assessmentritg.data.local.MessageRole
import ru.ritg.assessmentritg.data.local.MessageType
import ru.ritg.assessmentritg.data.model.Grade
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.utils.formatDateTime
import ru.ritg.assessmentritg.utils.formatScore
import ru.ritg.assessmentritg.utils.initialsOf

// Окно администратора: что ответил студент и как ответила модель.
// Показаны все попытки студента по дисциплине, от новых к старым.
@Composable
fun StudentAnswersDialog(
    target: AnswersTarget,
    attempts: List<AttemptAnswers>,
    dialogByAttempt: Map<String, List<DialogMessageEntity>> = emptyMap(),
    isLoading: Boolean,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initialsOf(target.studentName),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.studentName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = target.subjectTitle,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Ответы сотрудника и разбор ИИ",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Закрыть",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(10.dp))

                when {
                    isLoading -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }

                    attempts.isEmpty() -> NoAnswersState()

                    else -> LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        if (attempts.none { it.hasSavedAnswers }) {
                            item(key = "no-saved-answers") { NoSavedAnswersBanner() }
                        }
                        items(items = attempts, key = { it.attemptId }) { attempt ->
                            AttemptAnswersCard(
                                attempt = attempt,
                                dialog = dialogByAttempt[attempt.attemptId].orEmpty()
                            )
                        }
                    }
                }
            }
        }
    }
}

// Плашка «ответов нет».
@Composable
private fun NoSavedAnswersBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(
            text = "У этих попыток ответы не сохранены: они пройдены до включения разбора. " +
                "Новые попытки будут с полным разбором.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp)
        )
    }
}

// Пустое состояние без ответов.
@Composable
private fun ColumnScope.NoAnswersState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Ответы не сохранены",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Разбор появляется после завершения аттестации. Если сотрудник прошёл её раньше, " +
                "чем включили сохранение ответов, увидеть их не получится.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

// Карточка попытки с оценкой.
@Composable
private fun AttemptAnswersCard(
    attempt: AttemptAnswers,
    dialog: List<DialogMessageEntity> = emptyList()
) {
    val grade = Grading.gradeFor(attempt.score)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Попытка от ${formatDateTime(attempt.finishedAt)}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = buildString {
                            append("Вопросов в тесте: ${attempt.questionsTotal}")
                            append(" • ")
                            append(
                                if (attempt.hasSavedAnswers) {
                                    "ответов сохранено: ${attempt.answers.size}"
                                } else {
                                    "ответы не сохранены"
                                }
                            )
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${attempt.score}%",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = gradeColor(grade)
                )
                Spacer(modifier = Modifier.width(8.dp))
                GradeBadge(grade)
            }

            if (attempt.hasSavedAnswers) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                attempt.answers.forEachIndexed { index, answer ->
                    if (index > 0) {
                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    ReviewedAnswerBlock(number = index + 1, answer = answer)
                }
            } else {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Разбор этой попытки не сохранён — она пройдена до включения разбора ответов.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (dialog.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Журнал диалога",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(6.dp))
                dialog.forEach { message ->
                    DialogMessageLine(message)
                }
            }
        }
    }
}

// Строка журнала диалога попытки, только чтение.
@Composable
private fun DialogMessageLine(message: DialogMessageEntity) {
    val label = when {
        message.messageType == MessageType.QUESTION -> "Вопрос"
        message.messageType == MessageType.ANSWER -> "Ответ"
        message.messageType == MessageType.FEEDBACK -> "Модель"
        else -> "Система"
    }
    val accent = when (message.role) {
        MessageRole.USER -> MaterialTheme.colorScheme.tertiary
        MessageRole.ASSISTANT -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$label · ${formatDateTime(message.createdAt)}",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
        Text(
            text = message.content.ifBlank { "—" },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Блок разбора ответа.
@Composable
private fun ReviewedAnswerBlock(number: Int, answer: ReviewedAnswer) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Вопрос $number",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            val scoreColor = if (answer.score > 0) {
                Color(0xFF2E7D32)
            } else {
                Color(0xFFC62828)
            }
            Surface(
                color = scoreColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "${formatScore(answer.score)} / ${formatScore(answer.maxScore)}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = scoreColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = answer.questionText,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(10.dp))
        AnswerSection(
            title = "Ответ сотрудника",
            text = if (answer.hasAnswer) answer.userAnswer else "Ответ не дан",
            accent = false,
            muted = !answer.hasAnswer
        )
        Spacer(modifier = Modifier.height(8.dp))
        AnswerSection(
            title = "Ответ ИИ",
            text = answer.feedback.ifBlank { "Комментарий не сохранён" },
            accent = true,
            muted = answer.feedback.isBlank()
        )
        if (answer.points.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            ReviewedPointsBlock(answer.points)
        }
    }
}

// Секция ответа с заголовком и текстом.
@Composable
private fun AnswerSection(
    title: String,
    text: String,
    accent: Boolean,
    muted: Boolean
) {
    val container = if (accent) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = container,
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (accent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = text,
                fontSize = 12.sp,
                color = if (muted) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}

// Пункты разбора с вердиктами.
@Composable
private fun ReviewedPointsBlock(points: List<ReviewedPoint>) {
    val matched = points.count { it.verdict == PointVerdict.FULL }
    val total = points.size

    Text(
        text = "Ключевые пункты: засчитано $matched из $total",
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(6.dp))

    points.forEach { point ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(verdictColor(point.verdict))
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = point.title,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (point.evidence.isNotBlank()) {
                    Text(
                        text = "«${point.evidence}»",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = point.verdict.label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = verdictColor(point.verdict)
            )
        }
    }
}

// Цвет вердикта по пункту.
private fun verdictColor(verdict: PointVerdict): Color = when (verdict) {
    PointVerdict.FULL -> Color(0xFF2E7D32)
    PointVerdict.PARTIAL -> Color(0xFFEF6C00)
    PointVerdict.MISSED -> Color(0xFFC62828)
}
