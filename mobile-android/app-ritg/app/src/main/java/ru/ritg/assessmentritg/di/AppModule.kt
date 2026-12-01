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
import ru.ritg.assessmentritg.data.repository.MockAiEvaluator
import ru.ritg.assessmentritg.data.repository.MockQuestionGenerator
import ru.ritg.assessmentritg.data.repository.MockRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * Миграция 4 -> 5: попытки пользователей и привязка логов диалога к пользователю.
     * Данные (пользователи, аттестации, вопросы, логи) сохраняются.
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
     * Миграция 5 -> 6: файлы-материалы, привязанные к аттестации.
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

    @Provides
    @Singleton
    fun provideMockRepository(): MockRepository = MockRepository()

    /**
     * Здесь регистрируются все доступные ИИ-модели.
     * Для подключения реальной модели достаточно добавить её реализацию в списки.
     */
    @Provides
    @Singleton
    fun provideAiModelRegistry(): AiModelRegistry {
        val questionGenerator = MockQuestionGenerator()
        val answerEvaluator = MockAiEvaluator()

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
            .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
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
}