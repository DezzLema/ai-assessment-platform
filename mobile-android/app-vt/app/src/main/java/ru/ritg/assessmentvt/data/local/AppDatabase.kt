package ru.ritg.assessmentvt.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

// Локальная БД приложения. Схема повторяет серверную из docs/database-schema.md:
// те же имена таблиц, колонок и значений enum-ов, чтобы данные выгружались без правок.
@Database(
    entities = [
        // Пользователи и доступ
        DirectionEntity::class,
        UserEntity::class,
        AppSettingEntity::class,
        VerificationCodeEntity::class,
        PersonalAccessTokenEntity::class,
        SessionEntity::class,
        LegalDocumentEntity::class,
        UserConsentEntity::class,
        AccountDeletionRequestEntity::class,
        // Контент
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
        // ИИ
        AiModelEntity::class,
        AiModelSettingEntity::class,
        PromptTemplateEntity::class,
        PromptVersionEntity::class,
        AiRunEntity::class,
        // Попытки
        AttemptEntity::class,
        AttemptQuestionEntity::class,
        AttemptAnswerEntity::class,
        AttemptEventEntity::class,
        // Диалог и оценка
        DialogMessageEntity::class,
        AnswerEvaluationEntity::class,
        EvaluationPointEntity::class,
        // Аудит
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
        // Версия схемы БД.
        const val VERSION = 13
        const val NAME = "assessment_database"
    }
}
