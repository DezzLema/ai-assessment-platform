package ru.ritg.assessmentritg.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ru.ritg.assessmentritg.data.ai.AiModelInfo
import ru.ritg.assessmentritg.data.ai.AiModelRegistry
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.local.*
import ru.ritg.assessmentritg.data.remote.GenerationJobStore
import ru.ritg.assessmentritg.data.remote.MobileApi
import ru.ritg.assessmentritg.data.remote.MobileApiFactory
import ru.ritg.assessmentritg.data.remote.TokenStore
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import javax.inject.Singleton

/** Коды серверных моделей: локальных реализаций у них нет (см. provideAiModelRegistry). */
private const val SERVER_GENERATION_MODEL = "server-generator"
private const val SERVER_EVALUATION_MODEL = "server-evaluator"

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `dialog_logs` ADD COLUMN `userId` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `attempts` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`userId` INTEGER NOT NULL, " +
                    "`disciplineId` INTEGER NOT NULL, " +
                    "`score` INTEGER NOT NULL, " +
                    "`questionsTotal` INTEGER NOT NULL, " +
                    "`questionsAnswered` INTEGER NOT NULL, " +
                    "`startedAt` INTEGER NOT NULL, " +
                    "`finishedAt` INTEGER NOT NULL)"
            )
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `materials` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`subjectId` INTEGER NOT NULL, " +
                    "`originalName` TEXT NOT NULL, " +
                    "`mimeType` TEXT NOT NULL, " +
                    "`sizeBytes` INTEGER NOT NULL, " +
                    "`storedFileName` TEXT NOT NULL, " +
                    "`addedAt` INTEGER NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_materials_subjectId` ON `materials` (`subjectId`)")
        }
    }

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `questions` ADD COLUMN `isGenerated` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * v7 → v8: аддитивная миграция под синхронизацию с Laravel-бэкендом.
     *
     * Добавляются только новые колонки/таблица — существующие данные пользователя
     * (учётки, аттестации, вопросы, попытки, материалы, журнал диалога) сохраняются.
     * `externalId` — UUID сервера, локальные целочисленные ключи остаются как были.
     */
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `users` ADD COLUMN `externalId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `subjects` ADD COLUMN `externalId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `questions` ADD COLUMN `externalId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `externalId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `materials` ADD COLUMN `externalId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `syncedAt` INTEGER")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `resultJson` TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `directions` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`externalId` TEXT NOT NULL, " +
                    "`code` TEXT NOT NULL, " +
                    "`title` TEXT NOT NULL, " +
                    "`sortOrder` INTEGER NOT NULL, " +
                    "`isActive` INTEGER NOT NULL)"
            )
        }
    }

    /**
     * Генерация вопросов и проверка ответов в app-ritg выполняются сервером (ai-agent),
     * поэтому локальных реализаций нет: в реестре только описания моделей для подписей.
     * Рабочий список моделей приходит с сервера (bootstrap/`GET /api/mobile/ai`).
     */
    @Provides
    @Singleton
    fun provideAiModelRegistry(): AiModelRegistry = AiModelRegistry(
        generationModels = listOf(
            AiModelInfo(
                id = SERVER_GENERATION_MODEL,
                title = "Серверная генерация (ai-agent)",
                description = "Создаёт вопросы по материалам аттестации на сервере; банк общий с веб-админкой"
            )
        ),
        evaluationModels = listOf(
            AiModelInfo(
                id = SERVER_EVALUATION_MODEL,
                title = "Серверная проверка (ai-agent)",
                description = "Проверяет ответы по ключевым пунктам при загрузке попытки"
            )
        )
    )

    @Provides
    @Singleton
    fun provideAiSettingsRepository(
        @ApplicationContext context: Context
    ): AiSettingsRepository = AiSettingsRepository(context)

    /**
     * v8 → v9: прогресс попытки в Room, комментарий модели в журнале диалога,
     * «доступ с» у аттестации и авторитетные баллы сервера у попытки.
     * Миграция аддитивная: существующие данные не теряются.
     */
    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `exam_progress` (" +
                    "`subjectId` INTEGER NOT NULL, " +
                    "`attemptExternalId` TEXT NOT NULL, " +
                    "`questionsJson` TEXT NOT NULL, " +
                    "`answersJson` TEXT NOT NULL, " +
                    "`skippedJson` TEXT NOT NULL, " +
                    "`visitedJson` TEXT NOT NULL, " +
                    "`currentIndex` INTEGER NOT NULL, " +
                    "`startedAt` INTEGER NOT NULL, " +
                    "`expiresAt` INTEGER NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`subjectId`))"
            )
            db.execSQL("ALTER TABLE `dialog_logs` ADD COLUMN `modelFeedback` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `dialog_logs` ADD COLUMN `skipped` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `subjects` ADD COLUMN `availableFrom` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `percent` REAL")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `gradeCode` TEXT")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `earnedPoints` REAL")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `maxPoints` REAL")
            db.execSQL("ALTER TABLE `attempts` ADD COLUMN `needsReview` INTEGER NOT NULL DEFAULT 0")
        }
    }

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "assessment_database"
        )
            // Только аддитивные миграции: данные пользователя не стираются.
            .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()
    }

    @Provides
    @Singleton
    fun provideSessionManager(@ApplicationContext context: Context): SessionManager =
        SessionManager(context)

    @Provides
    @Singleton
    fun provideMaterialStorage(@ApplicationContext context: Context): MaterialStorage =
        MaterialStorage(context)

    @Provides
    fun provideDialogLogDao(db: AppDatabase): DialogLogDao = db.dialogLogDao()
    @Provides
    fun provideUserDao(db: AppDatabase): UserDao = db.userDao()
    @Provides
    fun provideSubjectDao(db: AppDatabase): SubjectDao = db.subjectDao()
    @Provides
    fun provideAttemptDao(db: AppDatabase): AttemptDao = db.attemptDao()
    @Provides
    fun provideMaterialDao(db: AppDatabase): MaterialDao = db.materialDao()
    @Provides
    fun provideDirectionDao(db: AppDatabase): DirectionDao = db.directionDao()
    @Provides
    fun provideExamProgressDao(db: AppDatabase): ExamProgressDao = db.examProgressDao()

    // --- Сеть ---

    @Provides
    @Singleton
    fun provideTokenStore(@ApplicationContext context: Context): TokenStore =
        TokenStore(context)

    @Provides
    @Singleton
    fun provideGenerationJobStore(@ApplicationContext context: Context): GenerationJobStore =
        GenerationJobStore(context)

    @Provides
    @Singleton
    fun provideMobileApi(tokenStore: TokenStore): MobileApi =
        MobileApiFactory(tokenStore).create()

    @Provides
    @Singleton
    fun provideMobileSyncRepository(
        mobileApi: MobileApi,
        tokenStore: TokenStore,
        sessionManager: SessionManager,
        userDao: UserDao,
        directionDao: DirectionDao,
        subjectDao: SubjectDao,
        attemptDao: AttemptDao,
        materialDao: MaterialDao,
        dialogLogDao: DialogLogDao,
        materialStorage: MaterialStorage,
        aiSettingsRepository: AiSettingsRepository,
        generationJobStore: GenerationJobStore
    ): MobileSyncRepository = MobileSyncRepository(
        api = mobileApi,
        tokenStore = tokenStore,
        sessionManager = sessionManager,
        userDao = userDao,
        directionDao = directionDao,
        subjectDao = subjectDao,
        attemptDao = attemptDao,
        materialDao = materialDao,
        dialogLogDao = dialogLogDao,
        materialStorage = materialStorage,
        aiSettingsRepository = aiSettingsRepository,
        generationJobStore = generationJobStore
    )
}
