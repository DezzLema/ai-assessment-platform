package ru.ritg.assessmentvt.data.repository

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.AiRunEntity
import ru.ritg.assessmentvt.data.local.AiRunStatus
import ru.ritg.assessmentvt.data.local.AnswerEvaluationEntity
import ru.ritg.assessmentvt.data.local.AnswerFormat
import ru.ritg.assessmentvt.data.local.AnswerStatus
import ru.ritg.assessmentvt.data.local.AssessmentAssignmentEntity
import ru.ritg.assessmentvt.data.local.AssessmentEntity
import ru.ritg.assessmentvt.data.local.AssessmentStatus
import ru.ritg.assessmentvt.data.local.AttemptAnswerEntity
import ru.ritg.assessmentvt.data.local.AttemptEntity
import ru.ritg.assessmentvt.data.local.AttemptEventEntity
import ru.ritg.assessmentvt.data.local.AttemptEventType
import ru.ritg.assessmentvt.data.local.AttemptQuestionEntity
import ru.ritg.assessmentvt.data.local.AttemptStatus
import ru.ritg.assessmentvt.data.local.ContentFormat
import ru.ritg.assessmentvt.data.local.DialogDao
import ru.ritg.assessmentvt.data.local.DialogMessageEntity
import ru.ritg.assessmentvt.data.local.EvaluationDao
import ru.ritg.assessmentvt.data.local.EvaluationPointEntity
import ru.ritg.assessmentvt.data.local.EvaluationStatus
import ru.ritg.assessmentvt.data.local.EvaluationType
import ru.ritg.assessmentvt.data.local.GradeScaleDao
import ru.ritg.assessmentvt.data.local.MessageRole
import ru.ritg.assessmentvt.data.local.MessageType
import ru.ritg.assessmentvt.data.local.PointStatus
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.newId
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.model.AttemptSnapshotCodec
import ru.ritg.assessmentvt.data.model.PointEvaluation
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.model.QuestionPoint
import ru.ritg.assessmentvt.data.model.SnapshotPoint
import ru.ritg.assessmentvt.data.local.AttemptDao
import kotlin.math.roundToInt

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
 * оценка каждого ответа → итог попытки, оценка по шкале, лог диалога и события.
 */
class ExamRepository(
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val evaluationDao: EvaluationDao,
    private val dialogDao: DialogDao,
    private val aiDao: AiDao,
    private val userDao: UserDao,
    private val gradeScaleDao: GradeScaleDao,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry,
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

        val bank = questionsForAssessment(assessment)
        if (bank.isEmpty()) {
            return StartExamOutcome.Failure("В этом тесте пока нет вопросов")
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
     * Завершает попытку и оценивает ответы. Повторный вызов идемпотентен:
     * для уже завершённой попытки возвращаются сохранённые оценки.
     */
    suspend fun finish(attemptId: String): FinishExamOutcome {
        val attempt = attemptDao.attemptById(attemptId)
            ?: return FinishExamOutcome.Failure("Попытка не найдена")

        if (attempt.status == AttemptStatus.GRADED || attempt.status == AttemptStatus.EXPIRED) {
            if (attempt.syncedAt == null) {
                mobileSync?.uploadAttempt(attemptId)
            }
            return FinishExamOutcome.Success(attempt, storedOutcomes(attemptId))
        }
        if (attempt.status !in setOf(
                AttemptStatus.IN_PROGRESS,
                AttemptStatus.SUBMITTED,
                AttemptStatus.GRADING
            )
        ) {
            return FinishExamOutcome.Failure("Попытка уже завершена")
        }

        // Если прошлая проверка прервалась (статус grading), чистим её следы,
        // чтобы диалог и оценки не задвоились.
        if (attempt.status == AttemptStatus.GRADING) {
            dialogDao.deleteForAttempt(attemptId)
            evaluationDao.deleteForAttempt(attemptId)
            aiDao.deleteRunsForAttempt(attemptId)
        }

        val assessment = subjectDao.assessmentById(attempt.assessmentId)
            ?: return FinishExamOutcome.Failure("Тест удалён")
        val questions = attemptDao.attemptQuestions(attemptId)
        if (questions.isEmpty()) return FinishExamOutcome.Failure("В попытке нет вопросов")

        val now = nowMillis()
        attemptDao.submitDrafts(attemptId, now)
        attemptDao.updateAttempt(attempt.copy(status = AttemptStatus.GRADING, updatedAt = now))

        val answers = attemptDao.answers(attemptId).associateBy { it.attemptQuestionId }
        val evaluatorCode = aiSettingsRepository.evaluationModelId.first()
        val evaluator = aiModelRegistry.answerEvaluator(evaluatorCode)
        val model = aiDao.modelByCode(evaluatorCode)
        val promptVersion = aiDao.activeVersionByCode(PROMPT_ANSWER_EVALUATION)

        var sequence = 1
        val outcomes = mutableListOf<AnswerOutcome>()
        var needsReviewAny = false

        questions.sortedBy { it.position }.forEach { item ->
            val answer = answers[item.id]
            val rawText = answer?.answerText.orEmpty()
            val skipped = answer?.status == AnswerStatus.SKIPPED
            val text = if (skipped) "" else rawText.trim()
            val hasAnswer = text.isNotBlank()
            val snapshots = AttemptSnapshotCodec.decode(item.pointsSnapshot)
            val evaluatorQuestion = Question(
                id = item.questionId ?: item.id,
                text = item.questionTextSnapshot,
                maxScore = item.maxScoreSnapshot.roundToInt().coerceAtLeast(1),
                points = snapshots.map { point ->
                    QuestionPoint(id = point.position, text = point.text, quote = point.quote)
                }
            )

            val runId = beginRun(
                attempt = attempt,
                assessment = assessment,
                modelId = model?.id,
                promptVersionId = promptVersion?.id,
                questionText = item.questionTextSnapshot,
                answerText = text
            )

            val result: EvaluationResult
            val evaluatorType: EvaluationType
            var failed = false
            if (!hasAnswer) {
                result = EvaluationResult(
                    score = 0.0,
                    maxScore = evaluatorQuestion.maxScore,
                    feedback = if (skipped) "Вопрос пропущен" else "Ответ не дан"
                )
                evaluatorType = EvaluationType.SYSTEM
                finishRun(runId, AiRunStatus.SUCCEEDED, """{"score":0,"system":true}""", 0)
            } else {
                evaluatorType = EvaluationType.AI
                val startedAt = nowMillis()
                val evaluation = runCatching { evaluator.evaluate(evaluatorQuestion, text) }
                result = evaluation.getOrElse { error ->
                    failed = true
                    EvaluationResult(
                        score = 0.0,
                        maxScore = evaluatorQuestion.maxScore,
                        feedback = error.message?.let { "Не удалось проверить ответ: $it" }
                            ?: "Не удалось проверить ответ",
                        needsReview = true
                    )
                }
                finishRun(
                    runId = runId,
                    status = if (failed) AiRunStatus.FAILED else AiRunStatus.SUCCEEDED,
                    response = buildJsonObject {
                        put("score", result.score)
                        put("maxScore", result.maxScore)
                        put("feedback", result.feedback)
                        put("needsReview", result.needsReview || failed)
                    }.toString(),
                    latencyMs = (nowMillis() - startedAt).toInt(),
                    error = if (failed) result.feedback else null
                )
            }

            val maxScore = item.maxScoreSnapshot
            val score = result.score.coerceIn(0.0, maxScore)
            val needsReview = failed || result.needsReview
            needsReviewAny = needsReviewAny || needsReview

            if (answer != null) {
                val evaluationId = newId()
                evaluationDao.clearFinal(answer.id, now)
                evaluationDao.insertEvaluation(
                    AnswerEvaluationEntity(
                        id = evaluationId,
                        attemptId = attemptId,
                        attemptAnswerId = answer.id,
                        questionId = item.questionId,
                        evaluatorType = evaluatorType,
                        modelId = if (evaluatorType == EvaluationType.AI) model?.id else null,
                        promptVersionId = if (evaluatorType == EvaluationType.AI) promptVersion?.id else null,
                        aiRunId = runId,
                        status = if (failed) EvaluationStatus.NEEDS_REVIEW else EvaluationStatus.COMPLETED,
                        score = score,
                        maxScore = maxScore,
                        feedback = result.feedback,
                        needsReview = needsReview,
                        isFinal = true,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                if (snapshots.isNotEmpty()) {
                    val byPosition = result.points.associateBy { it.id }
                    evaluationDao.insertPoints(
                        snapshots.map { snapshot ->
                            val verdict = byPosition[snapshot.position]
                            EvaluationPointEntity(
                                evaluationId = evaluationId,
                                position = snapshot.position,
                                pointTextSnapshot = snapshot.text,
                                status = verdict?.let { PointStatus.fromWire(it.status) } ?: PointStatus.NONE,
                                weight = snapshot.weight,
                                evidence = verdict?.evidence?.takeIf { it.isNotBlank() },
                                createdAt = now
                            )
                        }
                    )
                }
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
                    if (result.feedback.isNotBlank()) {
                        add(
                            DialogMessageEntity(
                                attemptId = attemptId,
                                userId = attempt.userId,
                                questionId = item.questionId,
                                sequence = sequence++,
                                role = MessageRole.ASSISTANT,
                                messageType = MessageType.FEEDBACK,
                                content = result.feedback,
                                contentFormat = ContentFormat.TEXT,
                                modelId = if (evaluatorType == EvaluationType.AI) model?.id else null,
                                promptVersionId = if (evaluatorType == EvaluationType.AI) promptVersion?.id else null,
                                aiRunId = runId,
                                createdAt = now
                            )
                        )
                    }
                }
            )

            outcomes += AnswerOutcome(
                attemptQuestionId = item.id,
                questionText = item.questionTextSnapshot,
                score = score,
                maxScore = maxScore,
                feedback = result.feedback,
                hasAnswer = hasAnswer,
                points = result.points
            )
        }

        val maxPoints = questions.sumOf { it.maxScoreSnapshot }
        val earnedPoints = outcomes.sumOf { it.score }
        val percent = if (maxPoints > 0) (earnedPoints / maxPoints * 100.0) else 0.0
        val scaleId = assessment.gradeScaleId ?: gradeScaleDao.defaultScale()?.id
        val gradeCode = scaleId?.let { gradeScaleDao.itemForPercent(it, percent)?.gradeCode }
        val expired = attempt.expiresAt < now
        val finishedAt = now

        val finished = attempt.copy(
            status = if (expired) AttemptStatus.EXPIRED else AttemptStatus.GRADED,
            submittedAt = attempt.submittedAt ?: now,
            finishedAt = finishedAt,
            durationSeconds = ((finishedAt - attempt.startedAt) / 1000L).toInt().coerceAtLeast(0),
            earnedPoints = earnedPoints,
            maxPoints = maxPoints,
            percent = percent,
            gradeCode = gradeCode,
            gradeScaleId = scaleId,
            needsReview = needsReviewAny,
            gradingModelId = model?.id,
            gradingPromptVersionId = promptVersion?.id,
            updatedAt = now
        )
        attemptDao.updateAttempt(finished)
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attemptId,
                userId = attempt.userId,
                type = if (expired) AttemptEventType.EXPIRED else AttemptEventType.SUBMITTED,
                payload = buildJsonObject { put("percent", percent) }.toString()
            )
        )
        attemptDao.insertEvent(
            AttemptEventEntity(
                attemptId = attemptId,
                userId = attempt.userId,
                type = AttemptEventType.GRADED,
                payload = buildJsonObject {
                    put("earnedPoints", earnedPoints)
                    put("maxPoints", maxPoints)
                    put("gradeCode", gradeCode ?: "")
                }.toString()
            )
        )

        // Результат уходит в веб-админку; при отсутствии сети попытка останется
        // syncedAt = null и будет дослана при следующем запуске.
        // Баллы авторитетны только после ответа сервера: он пересчитывает снимок
        // ответов сам (docs/exam-flow.md §5.2). Пока ответа нет — «ожидает проверки».
        val upload = mobileSync?.uploadAttempt(attemptId)
        val finalAttempt = if (upload is RemoteResult.Success) {
            attemptDao.attemptById(attemptId) ?: finished
        } else {
            val flagged = finished.copy(needsReview = true, updatedAt = nowMillis())
            attemptDao.updateAttempt(flagged)
            flagged
        }

        return FinishExamOutcome.Success(finalAttempt, outcomes)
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
                feedback = evaluation?.feedback.orEmpty(),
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
    ): StartExamOutcome.Success? {        val questionRows = attemptDao.attemptQuestions(attempt.id)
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

    private suspend fun beginRun(
        attempt: AttemptEntity,
        assessment: AssessmentEntity,
        modelId: String?,
        promptVersionId: String?,
        questionText: String,
        answerText: String
    ): String {
        val id = newId()
        val now = nowMillis()
        aiDao.insertRun(
            AiRunEntity(
                id = id,
                purpose = AiPurpose.EVALUATION,
                modelId = modelId,
                promptVersionId = promptVersionId,
                subjectId = assessment.subjectId,
                assessmentId = assessment.id,
                attemptId = attempt.id,
                requestPayload = buildJsonObject {
                    put("question", questionText.take(300))
                    put("answerChars", answerText.length)
                    put("answer", answerText.take(2000))
                }.toString(),
                status = AiRunStatus.PENDING,
                createdBy = attempt.userId,
                createdAt = now,
                updatedAt = now
            )
        )
        return id
    }

    private suspend fun finishRun(
        runId: String,
        status: AiRunStatus,
        response: String,
        latencyMs: Int,
        error: String? = null
    ) {
        if (runId.isEmpty()) return
        aiDao.markRun(
            id = runId,
            status = status,
            responsePayload = response,
            latencyMs = latencyMs,
            errorMessage = error,
            now = nowMillis()
        )
    }

    private companion object {
        const val PROMPT_ANSWER_EVALUATION = "answer_evaluation"
    }
}
