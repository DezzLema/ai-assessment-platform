package ru.ritg.assessmentvt.data.repository

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.ritg.assessmentvt.data.local.AnswerEvaluationEntity
import ru.ritg.assessmentvt.data.local.AnswerStatus
import ru.ritg.assessmentvt.data.local.AssessmentAssignmentEntity
import ru.ritg.assessmentvt.data.local.AssessmentEntity
import ru.ritg.assessmentvt.data.local.AttemptAnswerEntity
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.AttemptEntity
import ru.ritg.assessmentvt.data.local.AttemptEventEntity
import ru.ritg.assessmentvt.data.local.AttemptEventType
import ru.ritg.assessmentvt.data.local.AttemptQuestionEntity
import ru.ritg.assessmentvt.data.local.AttemptStatus
import ru.ritg.assessmentvt.data.local.ContentFormat
import ru.ritg.assessmentvt.data.local.DialogDao
import ru.ritg.assessmentvt.data.local.DialogMessageEntity
import ru.ritg.assessmentvt.data.local.EvaluationDao
import ru.ritg.assessmentvt.data.local.EvaluationStatus
import ru.ritg.assessmentvt.data.local.EvaluationType
import ru.ritg.assessmentvt.data.local.GradeScaleDao
import ru.ritg.assessmentvt.data.local.MessageRole
import ru.ritg.assessmentvt.data.local.MessageType
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.newId
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.model.AttemptSnapshotCodec
import ru.ritg.assessmentvt.data.model.PointEvaluation
import ru.ritg.assessmentvt.data.model.SnapshotPoint

/** Вопрос попытки в том виде, в котором его показывает экран теста. */
data class ExamQuestionItem(
    val attemptQuestionId: String,
    val questionId: String?,
    val position: Int,
    val text: String,
    val maxScore: Double,
    val points: List<SnapshotPoint>
)

data class StartedExam(
    val attempt: AttemptEntity,
    val assessment: AssessmentEntity,
    val subjectTitle: String,
    val questions: List<ExamQuestionItem>,
    val answers: Map<String, String>,
    val resumed: Boolean
)

sealed interface StartExamOutcome {
    data class Success(val exam: StartedExam) : StartExamOutcome
    data class Failure(val message: String) : StartExamOutcome
}

/** Итог проверки одного вопроса. */
data class AnswerOutcome(
    val attemptQuestionId: String,
    val questionText: String,
    val score: Double,
    val maxScore: Double,
    val feedback: String,
    val hasAnswer: Boolean,
    val points: List<PointEvaluation>
)

sealed interface FinishExamOutcome {
    data class Success(
        val attempt: AttemptEntity,
        val results: List<AnswerOutcome>
    ) : FinishExamOutcome

    data class Failure(val message: String) : FinishExamOutcome
}

/**
 * Жизненный цикл попытки по docs/database-schema.md §7:
 * старт (снимок вопросов и ответов) → черновики и пропуски → завершение →
 * загрузка снимка на сервер → итог попытки, оценка по шкале, лог диалога и события.
 *
 * Вопросы приходят из серверного банка (`GET /api/mobile/subjects/{id}/questions`),
 * а проверяет ответы облачная модель на сервере. Локальной проверки нет: пока сервер
 * не вернул балл и комментарий по вопросу, он помечается «Ожидает проверки».
 */
class ExamRepository(
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val evaluationDao: EvaluationDao,
    private val dialogDao: DialogDao,
    private val userDao: UserDao,
    private val gradeScaleDao: GradeScaleDao,
    private val mobileSync: MobileSyncRepository? = null
) {

    suspend fun startOrResume(assessmentId: String, userId: String): StartExamOutcome {
        val assessment = subjectDao.assessmentById(assessmentId)
            ?: return StartExamOutcome.Failure("Тест не найден")
        val user = userDao.getById(userId)
            ?: return StartExamOutcome.Failure("Пользователь не найден")
        val now = nowMillis()

        attemptDao.inProgressAttempt(userId)
            ?.takeIf { it.assessmentId == assessmentId }
            ?.let { existing ->
                if (existing.expiresAt > now) {
                    return loadStarted(existing, assessment, resumed = true)
                        ?: StartExamOutcome.Failure("Не удалось загрузить попытку")
                }
                closeExpired(existing)
            }

        // Незавершённые попытки по другим тестам закрываем, чтобы они не висели
        // в лимите попыток и не считались активными.
        attemptDao.attemptsForUser(userId)
            .filter { it.status == AttemptStatus.IN_PROGRESS && it.assessmentId != assessmentId }
            .forEach { stale ->
                attemptDao.updateAttempt(
                    stale.copy(
                        status = AttemptStatus.ABANDONED,
                        finishedAt = stale.finishedAt ?: stale.startedAt,
                        updatedAt = now
                    )
                )
                attemptDao.insertEvent(
                    AttemptEventEntity(
                        attemptId = stale.id,
                        userId = userId,
                        type = AttemptEventType.EXPIRED,
                        payload = """{"reason":"abandoned"}"""
                    )
                )
            }

        val assignment = pickAssignment(assessment.id, userId, user.directionId)
        val window = AttemptAccess.Window(
            availableFrom = assignment?.availableFrom ?: assessment.availableFrom,
            availableUntil = assignment?.availableUntil ?: assessment.availableUntil,
            maxAttempts = assignment?.maxAttempts ?: assessment.maxAttempts
        )
        val usedAttempts = attemptDao.countAttempts(assessmentId, userId)
        when (val decision = AttemptAccess.check(assessment.status, now, usedAttempts, window)) {
            is AttemptAccess.Decision.Denied -> return StartExamOutcome.Failure(
                denialMessage(decision.reason)
            )

            AttemptAccess.Decision.Allowed -> Unit
        }

        val bank = questionsForAttempt(assessment)
        if (bank.isEmpty()) {
            return StartExamOutcome.Failure(ExamMessages.EMPTY_BANK)
        }

        val attemptId = newId()
        val attempt = AttemptEntity(
            id = attemptId,
            assessmentId = assessment.id,
            userId = userId,
            attemptNumber = attemptDao.maxAttemptNumber(assessmentId, userId) + 1,
            status = AttemptStatus.IN_PROGRESS,
            startedAt = now,
            expiresAt = AttemptAccess.expiresAt(now, assessment.durationMinutes, window.availableUntil),
            createdAt = now,
            updatedAt = now
        )
        attemptDao.insertAttempt(attempt)

        val attemptQuestions = bank.mapIndexed { index, question ->
            AttemptQuestionEntity(
                attemptId = attemptId,
                questionId = question.id,
                position = index + 1,
                questionTextSnapshot = question.text,
                questionTypeSnapshot = question.type,
                maxScoreSnapshot = question.maxScore,
                pointsSnapshot = AttemptSnapshotCodec.encode(snapshotsFor(question))
            )
        }
        attemptDao.insertAttemptQuestions(attemptQuestions)
        attemptDao.insertAnswers(
            attemptQuestions.map { item ->
                AttemptAnswerEntity(
                    attemptId = attemptId,
                    attemptQuestionId = item.id,
                    questionId = item.questionId,
                    status = AnswerStatus.NOT_ANSWERED
                )
            }
        )
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attemptId,
                userId = userId,
                type = AttemptEventType.STARTED,
                payload = """{"assessmentId":"${assessment.id}","attemptNumber":${attempt.attemptNumber}}"""
            )
        )

        return loadStarted(attempt, assessment, resumed = false)
            ?: StartExamOutcome.Failure("Не удалось создать попытку")
    }

    suspend fun load(attemptId: String): StartedExam? {
        val attempt = attemptDao.attemptById(attemptId) ?: return null
        val assessment = subjectDao.assessmentById(attempt.assessmentId) ?: return null
        return loadStarted(attempt, assessment, resumed = true)?.exam
    }

    suspend fun saveDraft(attemptQuestionId: String, text: String) {
        val question = attemptDao.attemptQuestionById(attemptQuestionId) ?: return
        val attempt = attemptDao.attemptById(question.attemptId) ?: return
        if (attempt.status != AttemptStatus.IN_PROGRESS) return

        val answer = attemptDao.answerForQuestion(attemptQuestionId) ?: return
        val now = nowMillis()
        val trimmed = text.trim()
        val status = if (trimmed.isEmpty()) AnswerStatus.NOT_ANSWERED else AnswerStatus.DRAFT
        attemptDao.saveAnswer(answer.id, trimmed.ifEmpty { null }, status, now)
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attempt.id,
                userId = attempt.userId,
                type = if (answer.revision > 1) AttemptEventType.ANSWER_UPDATED else AttemptEventType.ANSWER_SAVED,
                questionId = question.questionId,
                payload = """{"attemptQuestionId":"${question.id}"}"""
            )
        )
    }

    suspend fun skipQuestion(attemptQuestionId: String) {
        val question = attemptDao.attemptQuestionById(attemptQuestionId) ?: return
        val attempt = attemptDao.attemptById(question.attemptId) ?: return
        if (attempt.status != AttemptStatus.IN_PROGRESS) return

        val answer = attemptDao.answerForQuestion(attemptQuestionId) ?: return
        val now = nowMillis()
        if (answer.answerText.isNullOrBlank()) {
            attemptDao.setAnswerStatus(answer.id, AnswerStatus.SKIPPED, now)
        }
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attempt.id,
                userId = attempt.userId,
                type = AttemptEventType.SKIPPED,
                questionId = question.questionId
            )
        )
    }

    suspend fun markQuestionViewed(attemptQuestionId: String) {
        val question = attemptDao.attemptQuestionById(attemptQuestionId) ?: return
        val attempt = attemptDao.attemptById(question.attemptId) ?: return
        if (attempt.status != AttemptStatus.IN_PROGRESS) return

        val now = nowMillis()
        attemptDao.markQuestionViewed(question.id, now)
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attempt.id,
                userId = attempt.userId,
                type = AttemptEventType.QUESTION_VIEWED,
                questionId = question.questionId,
                payload = """{"attemptQuestionId":"${question.id}"}"""
            )
        )
    }

    /**
     * Завершает попытку: сохраняет снимок и отправляет его на сервер, который сам
     * проверяет ответы облачной моделью. Повторный вызов идемпотентен: для уже
     * завершённой попытки возвращаются сохранённые оценки.
     *
     * Локально баллы не считаются: до ответа сервера каждый ответ помечен
     * «Ожидает проверки», а итоговый балл появляется только из ответа сервера.
     */
    /**
     * Перечитывает итог попытки с сервера. Нужно, если первая отправка совпала
     * со сбоем облачной модели и локально остался ноль, а сервер позже
     * пересчитал баллы.
     */
    suspend fun refreshResult(attemptId: String): FinishExamOutcome {
        val attempt = attemptDao.attemptById(attemptId)
            ?: return FinishExamOutcome.Failure("Попытка не найдена")

        val remote = mobileSync?.refreshAttemptFromServer(attemptId)
            ?: return FinishExamOutcome.Failure("Синхронизация недоступна")

        if (remote is RemoteResult.Failure) {
            return FinishExamOutcome.Failure(remote.message)
        }

        val refreshed = attemptDao.attemptById(attemptId) ?: attempt
        return FinishExamOutcome.Success(refreshed, storedOutcomes(attemptId))
    }

    suspend fun finish(attemptId: String): FinishExamOutcome {
        val attempt = attemptDao.attemptById(attemptId)
            ?: return FinishExamOutcome.Failure("Попытка не найдена")

        if (attempt.status == AttemptStatus.GRADED || attempt.status == AttemptStatus.EXPIRED) {
            if (attempt.syncedAt == null) {
                mobileSync?.uploadAttempt(attemptId)
            }
            val refreshed = attemptDao.attemptById(attemptId) ?: attempt
            return FinishExamOutcome.Success(refreshed, storedOutcomes(attemptId))
        }
        if (attempt.status !in setOf(
                AttemptStatus.IN_PROGRESS,
                AttemptStatus.SUBMITTED,
                AttemptStatus.GRADING
            )
        ) {
            return FinishExamOutcome.Failure("Попытка уже завершена")
        }

        // Если прошлая отправка прервалась (статус grading), чистим её следы,
        // чтобы диалог и оценки не задвоились.
        if (attempt.status == AttemptStatus.GRADING) {
            dialogDao.deleteForAttempt(attemptId)
            evaluationDao.deleteForAttempt(attemptId)
        }

        val assessment = subjectDao.assessmentById(attempt.assessmentId)
            ?: return FinishExamOutcome.Failure("Тест удалён")
        val questions = attemptDao.attemptQuestions(attemptId)
        if (questions.isEmpty()) return FinishExamOutcome.Failure("В попытке нет вопросов")

        val now = nowMillis()
        attemptDao.submitDrafts(attemptId, now)
        attemptDao.updateAttempt(attempt.copy(status = AttemptStatus.GRADING, updatedAt = now))

        val answers = attemptDao.answers(attemptId).associateBy { it.attemptQuestionId }
        var sequence = 1

        questions.sortedBy { it.position }.forEach { item ->
            val answer = answers[item.id]
            val skipped = answer?.status == AnswerStatus.SKIPPED
            val text = if (skipped) "" else answer?.answerText.orEmpty().trim()
            val hasAnswer = text.isNotBlank()

            // Пока сервер не ответил, балла нет: показываем «Ожидает проверки».
            val grading = ServerQuestionGradingMapper.map(
                server = null,
                maxScore = item.maxScoreSnapshot,
                skipped = skipped,
                hasAnswer = hasAnswer
            )

            if (answer != null) {
                val evaluationId = newId()
                evaluationDao.clearFinal(answer.id, now)
                evaluationDao.insertEvaluation(
                    AnswerEvaluationEntity(
                        id = evaluationId,
                        attemptId = attemptId,
                        attemptAnswerId = answer.id,
                        questionId = item.questionId,
                        evaluatorType = if (hasAnswer) EvaluationType.AI else EvaluationType.SYSTEM,
                        status = if (grading.needsReview) {
                            EvaluationStatus.NEEDS_REVIEW
                        } else {
                            EvaluationStatus.COMPLETED
                        },
                        score = grading.score,
                        maxScore = grading.maxScore,
                        feedback = grading.feedback,
                        needsReview = grading.needsReview,
                        isFinal = true,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                // Разбор по ключевым пунктам сервер пока не присылает: не выдаём
                // «не засчитано» за вердикт модели и оставляем пункты до его ответа.
            }

            dialogDao.insertAll(
                buildList {
                    add(
                        DialogMessageEntity(
                            attemptId = attemptId,
                            userId = attempt.userId,
                            questionId = item.questionId,
                            sequence = sequence++,
                            role = MessageRole.ASSISTANT,
                            messageType = MessageType.QUESTION,
                            content = item.questionTextSnapshot,
                            contentFormat = ContentFormat.TEXT,
                            createdAt = now
                        )
                    )
                    add(
                        DialogMessageEntity(
                            attemptId = attemptId,
                            userId = attempt.userId,
                            questionId = item.questionId,
                            sequence = sequence++,
                            role = MessageRole.USER,
                            messageType = MessageType.ANSWER,
                            content = text,
                            contentFormat = ContentFormat.TEXT,
                            metadata = if (skipped) """{"skipped":true}""" else null,
                            createdAt = now
                        )
                    )
                    add(
                        DialogMessageEntity(
                            attemptId = attemptId,
                            userId = attempt.userId,
                            questionId = item.questionId,
                            sequence = sequence++,
                            role = MessageRole.ASSISTANT,
                            messageType = MessageType.FEEDBACK,
                            content = grading.feedback,
                            contentFormat = ContentFormat.TEXT,
                            createdAt = now
                        )
                    )
                }
            )
        }

        val maxPoints = questions.sumOf { it.maxScoreSnapshot }
        val expired = attempt.expiresAt < now
        val finishedAt = now

        // Баллы, процент и оценку ставит сервер: до его ответа их нет.
        val submitted = attempt.copy(
            status = if (expired) AttemptStatus.EXPIRED else AttemptStatus.GRADED,
            submittedAt = attempt.submittedAt ?: now,
            finishedAt = finishedAt,
            durationSeconds = ((finishedAt - attempt.startedAt) / 1000L).toInt().coerceAtLeast(0),
            earnedPoints = null,
            maxPoints = maxPoints,
            percent = null,
            gradeCode = null,
            gradeScaleId = assessment.gradeScaleId ?: gradeScaleDao.defaultScale()?.id,
            needsReview = true,
            updatedAt = now
        )
        attemptDao.updateAttempt(submitted)
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attemptId,
                userId = attempt.userId,
                type = if (expired) AttemptEventType.EXPIRED else AttemptEventType.SUBMITTED,
                payload = buildJsonObject { put("maxPoints", maxPoints) }.toString()
            )
        )

        // Снимок ответов уходит на сервер; при отсутствии сети попытка останется
        // syncedAt = null и будет дослана при следующем запуске. Итоговые баллы,
        // оценки и комментарии по вопросам приходят только от сервера.
        val upload = mobileSync?.uploadAttempt(attemptId)
        val finalAttempt = attemptDao.attemptById(attemptId) ?: submitted
        if (upload is RemoteResult.Success) {
            attemptDao.insertEvent(
                AttemptEventEntity(
                    attemptId = attemptId,
                    userId = attempt.userId,
                    type = AttemptEventType.GRADED,
                    payload = buildJsonObject {
                        put("earnedPoints", finalAttempt.earnedPoints ?: 0.0)
                        put("maxPoints", finalAttempt.maxPoints ?: maxPoints)
                        put("gradeCode", finalAttempt.gradeCode ?: "")
                    }.toString()
                )
            )
        }

        return FinishExamOutcome.Success(finalAttempt, storedOutcomes(attemptId))
    }

    suspend fun storedOutcomes(attemptId: String): List<AnswerOutcome> {
        val questions = attemptDao.attemptQuestions(attemptId).associateBy { it.id }
        val answers = attemptDao.answers(attemptId).associateBy { it.attemptQuestionId }
        val evaluations = evaluationDao.forAttempt(attemptId)
            .filter { it.isFinal }
            .associateBy { it.attemptAnswerId }

        return questions.values.sortedBy { it.position }.map { item ->
            val answer = answers[item.id]
            val evaluation = answer?.let { evaluations[it.id] }
            val points = evaluation?.let { evaluationDao.pointsForEvaluation(it.id) }.orEmpty()
            AnswerOutcome(
                attemptQuestionId = item.id,
                questionText = item.questionTextSnapshot,
                score = evaluation?.score ?: 0.0,
                maxScore = item.maxScoreSnapshot,
                feedback = evaluation?.feedback ?: ExamMessages.PENDING_REVIEW,
                hasAnswer = !answer?.answerText.isNullOrBlank(),
                points = points.map { point ->
                    PointEvaluation(
                        id = point.position,
                        status = point.status.wire,
                        evidence = point.evidence.orEmpty()
                    )
                }
            )
        }
    }

    private suspend fun loadStarted(
        attempt: AttemptEntity,
        assessment: AssessmentEntity,
        resumed: Boolean
    ): StartExamOutcome.Success? {
        val questionRows = attemptDao.attemptQuestions(attempt.id)
        if (questionRows.isEmpty()) return null
        val answers = attemptDao.answers(attempt.id)
        val subjectTitle = subjectDao.subjectById(assessment.subjectId)?.title.orEmpty()
        return StartExamOutcome.Success(
            StartedExam(
                attempt = attempt,
                assessment = assessment,
                subjectTitle = subjectTitle,
                questions = questionRows.sortedBy { it.position }.map { row ->
                    ExamQuestionItem(
                        attemptQuestionId = row.id,
                        questionId = row.questionId,
                        position = row.position,
                        text = row.questionTextSnapshot,
                        maxScore = row.maxScoreSnapshot,
                        points = AttemptSnapshotCodec.decode(row.pointsSnapshot)
                    )
                },
                answers = answers.associate { it.attemptQuestionId to it.answerText.orEmpty() },
                resumed = resumed
            )
        )
    }

    /**
     * Вопросы для попытки. Основной путь — серверный банк: его наполняет
     * администратор/преподаватель, в том числе генерацией по материалу. Локальный
     * кэш используется только когда сервер недоступен (офлайн-режим).
     */
    private suspend fun questionsForAttempt(assessment: AssessmentEntity): List<QuestionEntity> {
        val remote = mobileSync?.loadExamQuestions(assessment.subjectId, assessment.id)
        val bank = when (remote) {
            is RemoteResult.Success -> remote.value
            else -> questionsForAssessment(assessment)
        }
        if (bank.isEmpty()) return emptyList()

        val limit = assessment.questionsCount.coerceAtLeast(1)
        val limited = if (bank.size > limit) bank.shuffled().take(limit) else bank
        return if (assessment.shuffleQuestions) limited.shuffled() else limited
    }

    private suspend fun questionsForAssessment(assessment: AssessmentEntity): List<QuestionEntity> {
        val selected = subjectDao.selectedQuestions(assessment.id)
        if (selected.isNotEmpty()) return selected

        val limit = assessment.questionsCount.coerceAtLeast(1)
        val random = subjectDao.randomQuestions(assessment.subjectId, limit)
        return if (assessment.shuffleQuestions) random.shuffled() else random
    }

    private suspend fun snapshotsFor(question: QuestionEntity): List<SnapshotPoint> =
        subjectDao.questionPoints(question.id).map { point ->
            SnapshotPoint(
                position = point.position,
                text = point.text,
                quote = point.quote.orEmpty(),
                weight = point.weight
            )
        }

    private suspend fun pickAssignment(
        assessmentId: String,
        userId: String,
        directionId: String?
    ): AssessmentAssignmentEntity? =
        subjectDao.assignmentsFor(assessmentId, userId, directionId)
            .sortedBy { if (it.userId == userId) 0 else 1 }
            .firstOrNull()

    private suspend fun closeExpired(attempt: AttemptEntity) {
        val at = attempt.expiresAt
        attemptDao.updateAttempt(
            attempt.copy(
                status = AttemptStatus.EXPIRED,
                submittedAt = attempt.submittedAt ?: at,
                finishedAt = attempt.finishedAt ?: at,
                updatedAt = nowMillis()
            )
        )
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attempt.id,
                userId = attempt.userId,
                type = AttemptEventType.EXPIRED,
                payload = """{"reason":"timer"}"""
            )
        )
    }

    private fun denialMessage(reason: AttemptAccess.DenyReason): String =
        when (reason) {
            AttemptAccess.DenyReason.NOT_PUBLISHED -> "Тест ещё не опубликован"
            AttemptAccess.DenyReason.NOT_STARTED_YET -> "Тест откроется позже"
            AttemptAccess.DenyReason.DEADLINE_PASSED -> "Срок сдачи истёк"
            AttemptAccess.DenyReason.NO_ATTEMPTS_LEFT -> "Использованы все попытки"
        }
}
