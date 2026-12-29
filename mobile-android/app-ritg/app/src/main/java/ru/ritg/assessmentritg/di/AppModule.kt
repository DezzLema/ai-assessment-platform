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
import ru.ritg.assessmentritg.data.auth.EmailVerificationService
import ru.ritg.assessmentritg.data.auth.LocalVerificationCodeSender
import ru.ritg.assessmentritg.data.auth.PasswordHasher
import ru.ritg.assessmentritg.data.auth.VerificationCodeSender
import ru.ritg.assessmentritg.data.bootstrap.DatabaseBootstrap
import ru.ritg.assessmentritg.data.bootstrap.DatabaseSeeder
import ru.ritg.assessmentritg.data.local.*
import ru.ritg.assessmentritg.data.local.migration.MIGRATION_9_10
import ru.ritg.assessmentritg.data.local.migration.MIGRATION_10_11
import ru.ritg.assessmentritg.data.local.migration.MIGRATION_11_12
import ru.ritg.assessmentritg.data.local.migration.MIGRATION_12_13
import ru.ritg.assessmentritg.data.remote.GenerationJobStore
import ru.ritg.assessmentritg.data.remote.MobileApi
import ru.ritg.assessmentritg.data.remote.MobileApiFactory
import ru.ritg.assessmentritg.data.remote.TokenStore
import ru.ritg.assessmentritg.data.repository.AuditRepository
import ru.ritg.assessmentritg.data.repository.AuthRepository
import ru.ritg.assessmentritg.data.repository.ExamRepository
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.UserAdminRepository
import javax.inject.Singleton

// Коды моделей по умолчанию: локальных реализаций у них нет.
private const val SERVER_GENERATION_MODEL = "server-generator"
private const val SERVER_EVALUATION_MODEL = "server-evaluator"

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    // Миграции 4 → 9 относятся к старым локальным таблицам.
    // Оставлены, чтобы устройства с прежней версией дошли до v10 без потери данных.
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

    // Создаёт локальную БД со всеми миграциями.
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
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13
            )
            // Защита от «кирпича» на устройствах с очень старой версией БД:
            // вместо падения приложение пересоздаст локальный кэш.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    // Доступ к таблицам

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

    // Инфраструктура

    // Сессия пользователя в DataStore.
    @Provides
    @Singleton
    fun provideSessionManager(@ApplicationContext context: Context): SessionManager =
        SessionManager(context)

    // Хранилище материалов в каталоге приложения.
    @Provides
    @Singleton
    fun provideMaterialStorage(@ApplicationContext context: Context): MaterialStorage =
        MaterialStorage(context)

    // Токен мобильной сессии.
    @Provides
    @Singleton
    fun provideTokenStore(@ApplicationContext context: Context): TokenStore =
        TokenStore(context)

    // Сохранённые задания генерации.
    @Provides
    @Singleton
    fun provideGenerationJobStore(@ApplicationContext context: Context): GenerationJobStore =
        GenerationJobStore(context)

    // Клиент мобильного API.
    @Provides
    @Singleton
    fun provideMobileApi(tokenStore: TokenStore): MobileApi =
        MobileApiFactory(tokenStore).create()

    @Provides
    @Singleton
    fun providePasswordHasher(): PasswordHasher = PasswordHasher()

    // Сервис кодов подтверждения.
    @Provides
    @Singleton
    fun provideEmailVerificationService(accessDao: AccessDao): EmailVerificationService =
        EmailVerificationService(accessDao)

    // Офлайн-отправитель кодов.
    @Provides
    @Singleton
    fun provideVerificationCodeSender(): VerificationCodeSender = LocalVerificationCodeSender()

    // Репозиторий аудита.
    @Provides
    @Singleton
    fun provideAuditRepository(auditDao: AuditDao): AuditRepository = AuditRepository(auditDao)

    // Репозиторий синхронизации с сервером.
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
        materialStorage: MaterialStorage,
        generationJobStore: GenerationJobStore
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
        materialStorage = materialStorage,
        generationJobStore = generationJobStore
    )

    // Репозитории

    // Репозиторий входа и регистрации.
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

    // Репозиторий управления пользователями.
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

    // Репозиторий прохождения тестов.
    @Provides
    @Singleton
    fun provideExamRepository(
        subjectDao: SubjectDao,
        attemptDao: AttemptDao,
        evaluationDao: EvaluationDao,
        dialogDao: DialogDao,
        userDao: UserDao,
        gradeScaleDao: GradeScaleDao,
        mobileSync: MobileSyncRepository
    ): ExamRepository = ExamRepository(
        subjectDao = subjectDao,
        attemptDao = attemptDao,
        evaluationDao = evaluationDao,
        dialogDao = dialogDao,
        userDao = userDao,
        gradeScaleDao = gradeScaleDao,
        mobileSync = mobileSync
    )

    // Наполнение БД начальными данными.
    @Provides
    @Singleton
    fun provideDatabaseSeeder(
        directionDao: DirectionDao,
        settingsDao: SettingsDao,
        gradeScaleDao: GradeScaleDao,
        userDao: UserDao,
        accessDao: AccessDao,
        subjectDao: SubjectDao,
        attemptDao: AttemptDao,
        passwordHasher: PasswordHasher
    ): DatabaseSeeder = DatabaseSeeder(
        directionDao = directionDao,
        settingsDao = settingsDao,
        gradeScaleDao = gradeScaleDao,
        userDao = userDao,
        accessDao = accessDao,
        subjectDao = subjectDao,
        attemptDao = attemptDao,
        passwordHasher = passwordHasher
    )

    // Готовность БД для первого экрана.
    @Provides
    @Singleton
    fun provideDatabaseBootstrap(seeder: DatabaseSeeder): DatabaseBootstrap =
        DatabaseBootstrap(seeder)

    // ИИ

    // Модели для экрана настроек.
    // Генерация и проверка идут на сервере, в реестре только описания моделей.
    @Provides
    @Singleton
    fun provideAiModelRegistry(): AiModelRegistry = AiModelRegistry(
        generationModels = listOf(
            AiModelInfo(
                id = SERVER_GENERATION_MODEL,
                title = "Облачная модель (ai-agent)",
                description = "Создаёт вопросы по материалам теста на сервере; банк общий с веб-админкой"
            )
        ),
        evaluationModels = listOf(
            AiModelInfo(
                id = SERVER_EVALUATION_MODEL,
                title = "Облачная модель (ai-agent)",
                description = "Проверяет ответы по ключевым пунктам на сервере и возвращает баллы"
            )
        )
    )

    // Репозиторий выбранных моделей.
    @Provides
    @Singleton
    fun provideAiSettingsRepository(aiDao: AiDao): AiSettingsRepository =
        AiSettingsRepository(aiDao = aiDao)
}
