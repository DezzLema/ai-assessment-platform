package ru.ritg.assessmentvt

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.auth.EmailVerificationService
import ru.ritg.assessmentvt.data.auth.LocalVerificationCodeSender
import ru.ritg.assessmentvt.data.auth.PasswordHasher
import ru.ritg.assessmentvt.data.local.AiModelEntity
import ru.ritg.assessmentvt.data.local.AiModelSettingEntity
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.AppDatabase
import ru.ritg.assessmentvt.data.local.AssessmentEntity
import ru.ritg.assessmentvt.data.local.AssessmentStatus
import ru.ritg.assessmentvt.data.local.AttemptStatus
import ru.ritg.assessmentvt.data.local.DirectionEntity
import ru.ritg.assessmentvt.data.local.GradeScaleEntity
import ru.ritg.assessmentvt.data.local.GradeScaleItemEntity
import ru.ritg.assessmentvt.data.local.LegalDocumentEntity
import ru.ritg.assessmentvt.data.local.LegalDocumentType
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.QuestionPointEntity
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.SubjectEntity
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.repository.AuditRepository
import ru.ritg.assessmentvt.data.repository.AuthRepository
import ru.ritg.assessmentvt.data.repository.ExamRepository
import ru.ritg.assessmentvt.data.repository.FinishExamOutcome
import ru.ritg.assessmentvt.data.repository.LoginOutcome
import ru.ritg.assessmentvt.data.repository.MockAiEvaluator
import ru.ritg.assessmentvt.data.repository.MockQuestionGenerator
import ru.ritg.assessmentvt.data.repository.RegisterOutcome
import ru.ritg.assessmentvt.data.repository.StartExamOutcome
import ru.ritg.assessmentvt.data.repository.VerifyOutcome

/**
 * Сквозные сценарии на реальной Room-базе (in-memory):
 * регистрация с кодом, вход, старт попытки, черновики и пропуски, проверка,
 * повторное завершение без дубликатов, лимит попыток и дедлайн.
 */
@RunWith(AndroidJUnit4::class)
class AppFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var auth: AuthRepository
    private lateinit var exam: ExamRepository
    private lateinit var sessionManager: SessionManager
    private lateinit var hasher: PasswordHasher

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        hasher = PasswordHasher()
        sessionManager = SessionManager(context)
        runBlocking { sessionManager.clearSession() }

        auth = AuthRepository(
            userDao = db.userDao(),
            accessDao = db.accessDao(),
            auditRepository = AuditRepository(db.auditDao()),
            sessionManager = sessionManager,
            passwordHasher = hasher,
            verificationService = EmailVerificationService(db.accessDao()),
            codeSender = LocalVerificationCodeSender()
        )

        val registry = AiModelRegistry(
            generationModels = listOf(
                ru.ritg.assessmentvt.data.ai.AiModelInfo("mock-generator", "Заглушка", "")
            ),
            generators = mapOf("mock-generator" to MockQuestionGenerator()),
            evaluationModels = listOf(
                ru.ritg.assessmentvt.data.ai.AiModelInfo("mock-evaluator", "Заглушка", "")
            ),
            evaluators = mapOf("mock-evaluator" to MockAiEvaluator())
        )
        exam = ExamRepository(
            subjectDao = db.subjectDao(),
            attemptDao = db.attemptDao(),
            evaluationDao = db.evaluationDao(),
            dialogDao = db.dialogDao(),
            aiDao = db.aiDao(),
            userDao = db.userDao(),
            gradeScaleDao = db.gradeScaleDao(),
            aiSettingsRepository = AiSettingsRepository(
                context = context,
                aiDao = db.aiDao(),
                defaultGenerationModelId = "mock-generator",
                defaultEvaluationModelId = "mock-evaluator"
            ),
            aiModelRegistry = registry
        )
    }

    @After
    fun tearDown() {
        db.close()
        runBlocking { sessionManager.clearSession() }
    }

    @Test
    fun registrationRequiresCodeAndLoginWorksAfterVerification() = runBlocking(Dispatchers.IO) {
        val now = nowMillis()
        db.directionDao().insertIfAbsent(DirectionEntity(code = "09.03.04", title = "Программная инженерия"))
        db.accessDao().insertLegalDocument(
            LegalDocumentEntity(
                type = LegalDocumentType.PERSONAL_DATA_CONSENT,
                version = "1.0",
                title = "Согласие",
                url = "https://ulstu.ru/",
                effectiveAt = now - 1
            )
        )
        val direction = db.directionDao().listActive().single()

        val registered = auth.register(
            fullName = "Сидоров Сидор Сидорович",
            directionId = direction.id,
            email = "Sidorov@Ulstu.RU",
            password = "strongpass1",
            consentToPersonalData = true
        )
        assertTrue(registered is RegisterOutcome.CodeSent)
        val code = (registered as RegisterOutcome.CodeSent).demoCode!!
        assertEquals(6, code.length)
        assertEquals("sidorov@ulstu.ru", registered.email)

        val stored = db.userDao().findByEmail("sidorov@ulstu.ru")
        assertNotNull(stored)
        assertNull("Без кода почта не подтверждена", stored!!.emailVerifiedAt)
        assertFalse("Пароль не хранится в открытом виде", stored.passwordHash.contains("strongpass1"))
        assertEquals(1, db.accessDao().consentsForUser(stored.id).size)

        val earlyLogin = auth.login("sidorov@ulstu.ru", "strongpass1")
        assertTrue(earlyLogin is LoginOutcome.Failure)
        assertTrue((earlyLogin as LoginOutcome.Failure).needsEmailVerification)
        val loginCode = earlyLogin.demoCode!!

        assertEquals(VerifyOutcome.Failure("Неверный код"), auth.verifyEmail("sidorov@ulstu.ru", "000000"))
        assertEquals(VerifyOutcome.Success, auth.verifyEmail("sidorov@ulstu.ru", loginCode))
        assertNotNull(db.userDao().findByEmail("sidorov@ulstu.ru")!!.emailVerifiedAt)

        val login = auth.login("sidorov@ulstu.ru", "strongpass1")
        assertTrue(login is LoginOutcome.Success)
        assertEquals("Сидоров Сидор Сидорович", (login as LoginOutcome.Success).user.fullName)

        val wrong = auth.login("sidorov@ulstu.ru", "wrongpass")
        assertTrue(wrong is LoginOutcome.Failure)
        assertEquals(1, db.userDao().findByEmail("sidorov@ulstu.ru")!!.failedLoginAttempts)
    }

    @Test
    fun examLifecyclePersistsDraftsSkipsDialogAndEvaluations() = runBlocking(Dispatchers.IO) {
        val seed = seedContent(questions = 3, questionsCount = 2)

        val started = exam.startOrResume(seed.assessmentId, seed.userId)
        assertTrue(started is StartExamOutcome.Success)
        val first = (started as StartExamOutcome.Success).exam
        assertEquals(2, first.questions.size)
        assertEquals(AttemptStatus.IN_PROGRESS, first.attempt.status)
        assertTrue("Дедлайн попытки не позже дедлайна теста", first.attempt.expiresAt <= seed.availableUntil)
        assertEquals(2, db.attemptDao().answers(first.attempt.id).size)

        val q1 = first.questions[0].attemptQuestionId
        val q2 = first.questions[1].attemptQuestionId
        exam.saveDraft(q1, "Подробный ответ на первый вопрос")
        exam.saveDraft(q2, "")
        exam.markQuestionViewed(q2)
        exam.skipQuestion(q2)

        val answers = db.attemptDao().answers(first.attempt.id).associateBy { it.attemptQuestionId }
        assertEquals("Подробный ответ на первый вопрос", answers[q1]!!.answerText)
        assertEquals(ru.ritg.assessmentvt.data.local.AnswerStatus.DRAFT, answers[q1]!!.status)
        assertEquals(ru.ritg.assessmentvt.data.local.AnswerStatus.SKIPPED, answers[q2]!!.status)

        val finished = exam.finish(first.attempt.id)
        assertTrue(finished is FinishExamOutcome.Success)
        val result = finished as FinishExamOutcome.Success
        assertEquals(AttemptStatus.GRADED, result.attempt.status)
        assertEquals(50.0, result.attempt.percent!!, 0.001)
        assertEquals(1.0, result.attempt.earnedPoints!!, 0.001)
        assertEquals(2.0, result.attempt.maxPoints!!, 0.001)
        assertEquals("2", result.attempt.gradeCode)
        assertNotNull(result.attempt.gradeScaleId)
        assertEquals(2, result.results.size)
        assertTrue(result.results[0].score > 0.0)

        val evaluations = db.evaluationDao().forAttempt(first.attempt.id)
        assertEquals(2, evaluations.size)
        assertTrue(evaluations.all { it.isFinal })
        assertEquals(0, db.evaluationDao().countNeedsReview(first.attempt.id))

        val dialog = db.dialogDao().forAttempt(first.attempt.id)
        assertEquals(6, dialog.size)
        assertEquals(
            listOf("assistant", "user", "assistant"),
            dialog.take(3).map { it.role.wire }
        )

        val events = db.attemptDao().events(first.attempt.id).map { it.type }
        assertTrue(events.contains(ru.ritg.assessmentvt.data.local.AttemptEventType.STARTED))
        assertTrue(events.contains(ru.ritg.assessmentvt.data.local.AttemptEventType.SKIPPED))
        assertTrue(events.contains(ru.ritg.assessmentvt.data.local.AttemptEventType.SUBMITTED))
        assertTrue(events.contains(ru.ritg.assessmentvt.data.local.AttemptEventType.GRADED))

        // Повторное завершение идемпотентно: лог и оценки не задваиваются.
        val again = exam.finish(first.attempt.id)
        assertTrue(again is FinishExamOutcome.Success)
        assertEquals(6, db.dialogDao().forAttempt(first.attempt.id).size)
        assertEquals(2, db.evaluationDao().forAttempt(first.attempt.id).size)
    }

    @Test
    fun secondAttemptGetsNextNumberAndDeadlineAndLimitAreEnforced() = runBlocking(Dispatchers.IO) {
        kotlinx.coroutines.withTimeout(90_000) {
            val seed = seedContent(questions = 2, questionsCount = 2, maxAttempts = 1)

            val first = exam.startOrResume(seed.assessmentId, seed.userId) as StartExamOutcome.Success
            exam.finish(first.exam.attempt.id)

            val denied = exam.startOrResume(seed.assessmentId, seed.userId)
            assertTrue(denied is StartExamOutcome.Failure)
            assertEquals("Использованы все попытки", (denied as StartExamOutcome.Failure).message)

            val open = seedContent(
                questions = 1,
                questionsCount = 1,
                maxAttempts = null,
                availableUntil = nowMillis() + 24 * 60 * 60 * 1000L
            )
            val started = exam.startOrResume(open.assessmentId, open.userId)
            assertTrue(started is StartExamOutcome.Success)
            assertEquals(1, (started as StartExamOutcome.Success).exam.attempt.attemptNumber)

            val expired = seedContent(
                questions = 1,
                questionsCount = 1,
                maxAttempts = null,
                availableUntil = nowMillis() - 60_000
            )
            val deadlineDenied = exam.startOrResume(expired.assessmentId, expired.userId)
            assertTrue(deadlineDenied is StartExamOutcome.Failure)
            assertEquals("Срок сдачи истёк", (deadlineDenied as StartExamOutcome.Failure).message)
            Unit
        }
    }

    private data class Seed(
        val userId: String,
        val assessmentId: String,
        val availableUntil: Long
    )

    private suspend fun seedContent(
        questions: Int,
        questionsCount: Int,
        maxAttempts: Int? = null,
        availableUntil: Long = nowMillis() + 7 * 24 * 60 * 60 * 1000L
    ): Seed {
        val now = nowMillis()
        val student = UserEntity(
            email = "student-${newSuffix()}@ulstu.ru",
            passwordHash = hasher.hash("studentpass"),
            fullName = "Студент Тестов",
            emailVerifiedAt = now
        )
        db.userDao().insert(student)

        val scale = db.gradeScaleDao().defaultScale() ?: GradeScaleEntity(
            code = "vt_5point",
            title = "Пятибалльная шкала ВТ",
            isDefault = true
        ).also { scale ->
            db.gradeScaleDao().insertScale(scale)
            db.gradeScaleDao().insertItems(
                listOf(
                    GradeScaleItemEntity(
                        gradeScaleId = scale.id,
                        gradeCode = "5",
                        label = "Отлично",
                        minPercent = 85.0,
                        maxPercent = 100.0,
                        sortOrder = 1
                    ),
                    GradeScaleItemEntity(
                        gradeScaleId = scale.id,
                        gradeCode = "4",
                        label = "Хорошо",
                        minPercent = 70.0,
                        maxPercent = 84.99,
                        sortOrder = 2
                    ),
                    GradeScaleItemEntity(
                        gradeScaleId = scale.id,
                        gradeCode = "3",
                        label = "Удовлетворительно",
                        minPercent = 60.0,
                        maxPercent = 69.99,
                        sortOrder = 3
                    ),
                    GradeScaleItemEntity(
                        gradeScaleId = scale.id,
                        gradeCode = "2",
                        label = "Неудовлетворительно",
                        minPercent = 0.0,
                        maxPercent = 59.99,
                        sortOrder = 4
                    )
                )
            )
        }

        val subject = SubjectEntity(title = "Предмет ${newSuffix()}", description = "Описание")
        db.subjectDao().insertSubject(subject)

        val assessment = AssessmentEntity(
            subjectId = subject.id,
            title = subject.title,
            status = AssessmentStatus.PUBLISHED,
            questionsCount = questionsCount,
            durationMinutes = 20,
            availableUntil = availableUntil,
            maxAttempts = maxAttempts,
            gradeScaleId = scale.id,
            publishedAt = now
        )
        db.subjectDao().insertAssessment(assessment)

        repeat(questions) { index ->
            val question = QuestionEntity(
                subjectId = subject.id,
                text = "Вопрос ${index + 1}: что такое регрессионное тестирование?",
                maxScore = 1.0
            )
            db.subjectDao().insertQuestion(question)
            db.subjectDao().insertQuestionPoints(
                listOf(
                    QuestionPointEntity(
                        questionId = question.id,
                        position = 1,
                        text = "Пункт A",
                        quote = "цитата A"
                    ),
                    QuestionPointEntity(
                        questionId = question.id,
                        position = 2,
                        text = "Пункт B",
                        quote = "цитата B"
                    )
                )
            )
        }

        val model = AiModelEntity(
            code = "mock-evaluator",
            provider = "internal",
            modelKey = "mock",
            displayName = "Заглушка"
        )
        db.aiDao().insertModel(model)
        // Повторный seed в одном тесте не должен ссылаться на несуществующий id.
        val storedModel = db.aiDao().modelByCode("mock-evaluator") ?: model
        db.aiDao().insertSetting(
            AiModelSettingEntity(purpose = AiPurpose.EVALUATION, modelId = storedModel.id, isActive = true)
        )

        return Seed(student.id, assessment.id, availableUntil)
    }

    private fun newSuffix(): String = java.util.UUID.randomUUID().toString().take(8)
}
