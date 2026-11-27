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
import ru.ritg.assessmentvt.data.local.*
import ru.ritg.assessmentvt.data.repository.AnswerEvaluator
import ru.ritg.assessmentvt.data.repository.MockAiEvaluator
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

    @Provides
    @Singleton
    fun provideMockRepository(): MockRepository = MockRepository()

    @Provides
    @Singleton
    fun provideAnswerEvaluator(): AnswerEvaluator = MockAiEvaluator()

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "assessment_database"
        )
            .addMigrations(MIGRATION_4_5)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    @Provides
    @Singleton
    fun provideSessionManager(@ApplicationContext context: Context): SessionManager =
        SessionManager(context)

    @Provides
    fun provideDialogLogDao(db: AppDatabase): DialogLogDao = db.dialogLogDao()
    @Provides
    fun provideUserDao(db: AppDatabase): UserDao = db.userDao()
    @Provides
    fun provideSubjectDao(db: AppDatabase): SubjectDao = db.subjectDao()
    @Provides
    fun provideAttemptDao(db: AppDatabase): AttemptDao = db.attemptDao()
}