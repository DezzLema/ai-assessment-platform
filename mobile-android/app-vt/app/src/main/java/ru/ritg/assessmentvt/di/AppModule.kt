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
import ru.ritg.assessmentvt.data.ai.PromptRepository
import ru.ritg.assessmentvt.data.ai.ollama.MaterialTextExtractor
import ru.ritg.assessmentvt.data.ai.ollama.OllamaAnswerEvaluator
import ru.ritg.assessmentvt.data.ai.ollama.OllamaClient
import ru.ritg.assessmentvt.data.ai.ollama.OllamaQuestionGenerator
import ru.ritg.assessmentvt.data.auth.EmailVerificationService
import ru.ritg.assessmentvt.data.auth.LocalVerificationCodeSender
import ru.ritg.assessmentvt.data.auth.PasswordHasher
import ru.ritg.assessmentvt.data.auth.VerificationCodeSender
import ru.ritg.assessmentvt.data.bootstrap.DatabaseBootstrap
import ru.ritg.assessmentvt.data.bootstrap.DatabaseSeeder
import ru.ritg.assessmentvt.data.local.*
import ru.ritg.assessmentvt.data.local.migration.MIGRATION_9_10
import ru.ritg.assessmentvt.data.local.migration.MIGRATION_10_11
import ru.ritg.assessmentvt.data.remote.MobileApi
import ru.ritg.assessmentvt.data.remote.MobileApiFactory
import ru.ritg.assessmentvt.data.remote.TokenStore
import ru.ritg.assessmentvt.data.repository.AuditRepository
import ru.ritg.assessmentvt.data.repository.AuthRepository
import ru.ritg.assessmentvt.data.repository.ExamRepository
import ru.ritg.assessmentvt.data.repository.MobileSyncRepository
import ru.ritg.assessmentvt.data.repository.MockAiEvaluator
import ru.ritg.assessmentvt.data.repository.MockQuestionGenerator
import ru.ritg.assessmentvt.data.repository.MockRepository
import ru.ritg.assessmentvt.data.repository.UserAdminRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * Миграции 4 → 9 относятся к старым локальным таблицам. Они оставлены,
     * чтобы устройства с любой прежней версией дошли до v10 без потери данных.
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

    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `questions` ADD COLUMN `pointsJson` TEXT NOT NULL DEFAULT ''")
        }
    }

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
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            AppDatabase.NAME
        )
            .addMigrations(
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10(context),
                MIGRATION_10_11
            )
            // Защита от «кирпича» на устройствах с очень старой версией БД:
            // вместо падения приложение пересоздаст локальный кэш.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    // --- DAO ---

    @Provides
    fun provideDirectionDao(db: AppDatabase): DirectionDao = db.directionDao()

    @Provides
    fun provideUserDao(db: AppDatabase): UserDao = db.userDao()

    @Provides
    fun provideSettingsDao(db: AppDatabase): SettingsDao = db.settingsDao()

    @Provides
    fun provideAccessDao(db: AppDatabase): AccessDao = db.accessDao()

    @Provides
    fun provideGradeScaleDao(db: AppDatabase): GradeScaleDao = db.gradeScaleDao()

    @Provides
    fun provideSubjectDao(db: AppDatabase): SubjectDao = db.subjectDao()

    @Provides
    fun provideMaterialDao(db: AppDatabase): MaterialDao = db.materialDao()

    @Provides
    fun provideAiDao(db: AppDatabase): AiDao = db.aiDao()

    @Provides
    fun provideAttemptDao(db: AppDatabase): AttemptDao = db.attemptDao()

    @Provides
    fun provideDialogDao(db: AppDatabase): DialogDao = db.dialogDao()

    @Provides
    fun provideEvaluationDao(db: AppDatabase): EvaluationDao = db.evaluationDao()

    @Provides
    fun provideAuditDao(db: AppDatabase): AuditDao = db.auditDao()

    // --- Инфраструктура ---

    @Provides
    @Singleton
    fun provideSessionManager(@ApplicationContext context: Context): SessionManager =
        SessionManager(context)

    @Provides
    @Singleton
    fun provideMaterialStorage(@ApplicationContext context: Context): MaterialStorage =
        MaterialStorage(context)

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
    fun providePasswordHasher(): PasswordHasher = PasswordHasher()

    @Provides
    @Singleton
    fun provideEmailVerificationService(accessDao: AccessDao): EmailVerificationService =
        EmailVerificationService(accessDao)

    @Provides
    @Singleton
    fun provideVerificationCodeSender(): VerificationCodeSender = LocalVerificationCodeSender()

    @Provides
    @Singleton
    fun provideAuditRepository(auditDao: AuditDao): AuditRepository = AuditRepository(auditDao)

    @Provides
    @Singleton
    fun provideMobileSyncRepository(
        mobileApi: MobileApi,
        tokenStore: TokenStore,
        sessionManager: SessionManager,
        userDao: UserDao,
        directionDao: DirectionDao,
        subjectDao: SubjectDao,
        materialDao: MaterialDao,
        attemptDao: AttemptDao,
        dialogDao: DialogDao,
        evaluationDao: EvaluationDao,
        aiDao: AiDao,
        gradeScaleDao: GradeScaleDao,
        materialStorage: MaterialStorage
    ): MobileSyncRepository = MobileSyncRepository(
        api = mobileApi,
        tokenStore = tokenStore,
        sessionManager = sessionManager,
        userDao = userDao,
        directionDao = directionDao,
        subjectDao = subjectDao,
        materialDao = materialDao,
        attemptDao = attemptDao,
        dialogDao = dialogDao,
        evaluationDao = evaluationDao,
        aiDao = aiDao,
        gradeScaleDao = gradeScaleDao,
        materialStorage = materialStorage
    )

    // --- Репозитории ---

    @Provides
    @Singleton
    fun provideAuthRepository(
        userDao: UserDao,
        accessDao: AccessDao,
        auditRepository: AuditRepository,
        sessionManager: SessionManager,
        passwordHasher: PasswordHasher,
        verificationService: EmailVerificationService,
        codeSender: VerificationCodeSender,
        mobileSync: MobileSyncRepository
    ): AuthRepository = AuthRepository(
        userDao = userDao,
        accessDao = accessDao,
        auditRepository = auditRepository,
        sessionManager = sessionManager,
        passwordHasher = passwordHasher,
        verificationService = verificationService,
        codeSender = codeSender,
        mobileSync = mobileSync
    )

    @Provides
    @Singleton
    fun provideUserAdminRepository(
        userDao: UserDao,
        auditRepository: AuditRepository,
        passwordHasher: PasswordHasher,
        mobileSync: MobileSyncRepository
    ): UserAdminRepository = UserAdminRepository(
        userDao,
        auditRepository,
        passwordHasher,
        mobileSync
    )

    @Provides
    @Singleton
    fun provideExamRepository(
        subjectDao: SubjectDao,
        attemptDao: AttemptDao,
        evaluationDao: EvaluationDao,
        dialogDao: DialogDao,
        aiDao: AiDao,
        userDao: UserDao,
        gradeScaleDao: GradeScaleDao,
        aiSettingsRepository: AiSettingsRepository,
        aiModelRegistry: AiModelRegistry,
        mobileSync: MobileSyncRepository
    ): ExamRepository = ExamRepository(
        subjectDao = subjectDao,
        attemptDao = attemptDao,
        evaluationDao = evaluationDao,
        dialogDao = dialogDao,
        aiDao = aiDao,
        userDao = userDao,
        gradeScaleDao = gradeScaleDao,
        aiSettingsRepository = aiSettingsRepository,
        aiModelRegistry = aiModelRegistry,
        mobileSync = mobileSync
    )

    @Provides
    @Singleton
    fun provideDatabaseSeeder(
        directionDao: DirectionDao,
        settingsDao: SettingsDao,
        gradeScaleDao: GradeScaleDao,
        aiDao: AiDao,
        userDao: UserDao,
        accessDao: AccessDao,
        subjectDao: SubjectDao,
        attemptDao: AttemptDao,
        passwordHasher: PasswordHasher
    ): DatabaseSeeder = DatabaseSeeder(
        directionDao = directionDao,
        settingsDao = settingsDao,
        gradeScaleDao = gradeScaleDao,
        aiDao = aiDao,
        userDao = userDao,
        accessDao = accessDao,
        subjectDao = subjectDao,
        attemptDao = attemptDao,
        passwordHasher = passwordHasher
    )

    @Provides
    @Singleton
    fun provideDatabaseBootstrap(seeder: DatabaseSeeder): DatabaseBootstrap =
        DatabaseBootstrap(seeder)

    // --- ИИ ---

    @Provides
    @Singleton
    fun provideMockRepository(): MockRepository = MockRepository()

    @Provides
    @Singleton
    fun provideOllamaClient(): OllamaClient = OllamaClient()

    @Provides
    @Singleton
    fun provideMaterialTextExtractor(): MaterialTextExtractor = MaterialTextExtractor()

    @Provides
    @Singleton
    fun providePromptRepository(aiDao: AiDao): PromptRepository = PromptRepository(aiDao)

    /**
     * Здесь регистрируются все доступные ИИ-модели.
     * Первая модель в списке используется по умолчанию.
     */
    @Provides
    @Singleton
    fun provideAiModelRegistry(
        aiSettingsRepository: AiSettingsRepository,
        ollamaClient: OllamaClient,
        materialTextExtractor: MaterialTextExtractor,
        promptRepository: PromptRepository
    ): AiModelRegistry {
        val mockGenerator = MockQuestionGenerator()
        val mockEvaluator = MockAiEvaluator()
        val ollamaGenerator = OllamaQuestionGenerator(
            client = ollamaClient,
            settingsRepository = aiSettingsRepository,
            extractor = materialTextExtractor,
            prompts = promptRepository
        )
        val ollamaEvaluator = OllamaAnswerEvaluator(
            client = ollamaClient,
            settingsRepository = aiSettingsRepository,
            prompts = promptRepository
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
        @ApplicationContext context: Context,
        aiDao: AiDao
    ): AiSettingsRepository = AiSettingsRepository(
        context = context,
        aiDao = aiDao,
        defaultGenerationModelId = OllamaQuestionGenerator.MODEL_ID,
        defaultEvaluationModelId = OllamaAnswerEvaluator.MODEL_ID
    )
}
