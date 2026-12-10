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
import ru.ritg.assessmentritg.data.remote.MobileApi
import ru.ritg.assessmentritg.data.remote.MobileApiFactory
import ru.ritg.assessmentritg.data.remote.TokenStore
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.MockAiEvaluator
import ru.ritg.assessmentritg.data.repository.MockQuestionGenerator
import javax.inject.Singleton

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

    @Provides
    @Singleton
    fun provideAiModelRegistry(): AiModelRegistry {
        val questionGenerator = MockQuestionGenerator()
        val answerEvaluator = MockAiEvaluator()

        // TODO(ai): после переноса настроек ИИ на сервер здесь должны появиться серверные
        // модели; сейчас генерация/проверка работают на локальных заглушках, а настройки
        // ИИ из веб-админки в app-ritg не приезжают.
        return AiModelRegistry(
            generationModels = listOf(
                AiModelInfo(
                    id = questionGenerator.modelId,
                    title = questionGenerator.modelTitle,
                    description = "Генерирует вопросы по материалам аттестации (временная заглушка)"
                )
            ),
            generators = mapOf(questionGenerator.modelId to questionGenerator),
            evaluationModels = listOf(
                AiModelInfo(
                    id = answerEvaluator.modelId,
                    title = answerEvaluator.modelTitle,
                    description = "Проверяет ответы после завершения аттестации (временная заглушка)"
                )
            ),
            evaluators = mapOf(answerEvaluator.modelId to answerEvaluator)
        )
    }

    @Provides
    @Singleton
    fun provideAiSettingsRepository(
        @ApplicationContext context: Context,
        aiModelRegistry: AiModelRegistry
    ): AiSettingsRepository = AiSettingsRepository(
        context = context,
        defaultGenerationModelId = aiModelRegistry.defaultGenerationModelId,
        defaultEvaluationModelId = aiModelRegistry.defaultEvaluationModelId
    )

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "assessment_database"
        )
            // Только аддитивные миграции: данные пользователя не стираются.
            .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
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

    // --- Сеть ---

    @Provides
    @Singleton
    fun provideTokenStore(@ApplicationContext context: Context): TokenStore =
        TokenStore(context)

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
        materialStorage: MaterialStorage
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
        materialStorage = materialStorage
    )
}
