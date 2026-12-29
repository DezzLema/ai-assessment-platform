package ru.ritg.assessmentritg.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Локальная БД приложения.
 * Схема совпадает с серверной: те же таблицы, колонки и значения enum-ов.
 */
@Database(
    entities = [
        // 4.1. Пользователи и доступ
        DirectionEntity::class,
        UserEntity::class,
        AppSettingEntity::class,
        VerificationCodeEntity::class,
        PersonalAccessTokenEntity::class,
        SessionEntity::class,
        LegalDocumentEntity::class,
        UserConsentEntity::class,
        AccountDeletionRequestEntity::class,
        // 4.2. Контент
        SubjectEntity::class,
        GradeScaleEntity::class,
        GradeScaleItemEntity::class,
        AssessmentEntity::class,
        AssessmentAssignmentEntity::class,
        QuestionEntity::class,
        QuestionPointEntity::class,
        AssessmentQuestionEntity::class,
        MaterialEntity::class,
        MaterialChunkEntity::class,
        // 4.3. ИИ
        AiModelEntity::class,
        AiModelSettingEntity::class,
        PromptTemplateEntity::class,
        PromptVersionEntity::class,
        AiRunEntity::class,
        // 4.4. Попытки
        AttemptEntity::class,
        AttemptQuestionEntity::class,
        AttemptAnswerEntity::class,
        AttemptEventEntity::class,
        // 4.5. Диалог и оценка
        DialogMessageEntity::class,
        AnswerEvaluationEntity::class,
        EvaluationPointEntity::class,
        // 4.6. Аудит
        AuditLogEntity::class
    ],
    version = AppDatabase.VERSION,
    exportSchema = true
)
@TypeConverters(DatabaseConverters::class)
abstract class AppDatabase : RoomDatabase() {

    // Доступ к таблицам.
    abstract fun directionDao(): DirectionDao
    abstract fun userDao(): UserDao
    abstract fun settingsDao(): SettingsDao
    abstract fun accessDao(): AccessDao
    abstract fun gradeScaleDao(): GradeScaleDao
    abstract fun subjectDao(): SubjectDao
    abstract fun materialDao(): MaterialDao
    abstract fun aiDao(): AiDao
    abstract fun attemptDao(): AttemptDao
    abstract fun dialogDao(): DialogDao
    abstract fun evaluationDao(): EvaluationDao
    abstract fun auditDao(): AuditDao

    companion object {
        // v11 — отметка отправки попытки на сервер (syncedAt).
        const val VERSION = 13
        const val NAME = "assessment_ritg_database"
    }
}
