package ru.ritg.assessmentvt.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ru.ritg.assessmentvt.data.ai.AiModelInfo
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.ollama.MaterialTextExtractor
import ru.ritg.assessmentvt.data.ai.ollama.OllamaAnswerEvaluator
import ru.ritg.assessmentvt.data.ai.ollama.OllamaClient
import ru.ritg.assessmentvt.data.ai.ollama.OllamaQuestionGenerator
import ru.ritg.assessmentvt.data.local.*
import ru.ritg.assessmentvt.data.repository.MockAiEvaluator
import ru.ritg.assessmentvt.data.repository.MockQuestionGenerator
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * Миграция 4 -> 5: попытки пользователей и привязка логов диалога к пользователю.
     * Данные (пользователи, предметы, вопросы, логи) сохраняются.
     */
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

    /**
     * Миграция 5 -> 6: файлы-материалы, привязанные к предмету.
     */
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

    /**
     * Миграция 6 -> 7: признак вопроса, сгенерированного ИИ.
     */
    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `questions` ADD COLUMN `isGenerated` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Миграция 7 -> 8: ключевые пункты ответа для проверки моделью.
     */
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `questions` ADD COLUMN `pointsJson` TEXT NOT NULL DEFAULT ''")
        }
    }

    /**
     * Миграция 8 -> 9: сохранённые ответы студентов и разбор от модели.
     */
    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `answer_reviews` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`attemptId` INTEGER NOT NULL, " +
                    "`userId` INTEGER NOT NULL, " +
                    "`subjectId` INTEGER NOT NULL, " +
                    "`questionId` TEXT NOT NULL, " +
                    "`questionText` TEXT NOT NULL, " +
                    "`userAnswer` TEXT NOT NULL, " +
                    "`score` REAL NOT NULL, " +
                    "`maxScore` INTEGER NOT NULL, " +
                    "`feedback` TEXT NOT NULL, " +
                    "`pointsJson` TEXT NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_answer_reviews_userId_subjectId` " +
                    "ON `answer_reviews` (`userId`, `subjectId`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_answer_reviews_attemptId` " +
                    "ON `answer_reviews` (`attemptId`)"
            )
        }
    }

    @Provides
    @Singleton
    fun provideMockRepository(): MockRepository = MockRepository()

    @Provides
    @Singleton
    fun provideOllamaClient(): OllamaClient = OllamaClient()

    @Provides
    @Singleton
    fun provideMaterialTextExtractor(): MaterialTextExtractor = MaterialTextExtractor()

    /**
     * Здесь регистрируются все доступные ИИ-модели.
     * Первая модель в списке используется по умолчанию.
     */
    @Provides
    @Singleton
    fun provideAiModelRegistry(
        aiSettingsRepository: AiSettingsRepository,
        ollamaClient: OllamaClient,
        materialTextExtractor: MaterialTextExtractor
    ): AiModelRegistry {
        val mockGenerator = MockQuestionGenerator()
        val mockEvaluator = MockAiEvaluator()
        val ollamaGenerator = OllamaQuestionGenerator(
            client = ollamaClient,
            settingsRepository = aiSettingsRepository,
            extractor = materialTextExtractor
        )
        val ollamaEvaluator = OllamaAnswerEvaluator(
            client = ollamaClient,
            settingsRepository = aiSettingsRepository
        )

        return AiModelRegistry(
            generationModels = listOf(
                AiModelInfo(
                    id = ollamaGenerator.modelId,
                    title = ollamaGenerator.modelTitle,
                    description = "Пишет вопросы по материалам через локальную Ollama"
                ),
                AiModelInfo(
                    id = mockGenerator.modelId,
                    title = mockGenerator.modelTitle,
                    description = "Генерирует вопросы по названиям материалов (временная заглушка)"
                )
            ),
            generators = mapOf(
                ollamaGenerator.modelId to ollamaGenerator,
                mockGenerator.modelId to mockGenerator
            ),
            evaluationModels = listOf(
                AiModelInfo(
                    id = ollamaEvaluator.modelId,
                    title = ollamaEvaluator.modelTitle,
                    description = "Проверяет ответы по ключевым пунктам через локальную Ollama"
                ),
                AiModelInfo(
                    id = mockEvaluator.modelId,
                    title = mockEvaluator.modelTitle,
                    description = "Простая проверка длины ответа (временная заглушка)"
                )
            ),
            evaluators = mapOf(
                ollamaEvaluator.modelId to ollamaEvaluator,
                mockEvaluator.modelId to mockEvaluator
            )
        )
    }

    @Provides
    @Singleton
    fun provideAiSettingsRepository(
        @ApplicationContext context: Context
    ): AiSettingsRepository = AiSettingsRepository(
        context = context,
        defaultGenerationModelId = OllamaQuestionGenerator.MODEL_ID,
        defaultEvaluationModelId = OllamaAnswerEvaluator.MODEL_ID
    )

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "assessment_database"
        )
            .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .fallbackToDestructiveMigration(dropAllTables = true)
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
    fun provideAnswerReviewDao(db: AppDatabase): AnswerReviewDao = db.answerReviewDao()
}