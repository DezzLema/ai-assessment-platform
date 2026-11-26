package ru.ritg.assessmentvt.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ru.ritg.assessmentvt.data.local.AppDatabase
import ru.ritg.assessmentvt.data.local.DialogLogDao
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.repository.AnswerEvaluator
import ru.ritg.assessmentvt.data.repository.MockAiEvaluator
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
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
        ).fallbackToDestructiveMigration().build() // Добавлен fallbackToDestructiveMigration для простоты разработки (при смене версии БД данные удалятся)
    }

    @Provides
    fun provideDialogLogDao(db: AppDatabase): DialogLogDao = db.dialogLogDao()

    @Provides
    fun provideUserDao(db: AppDatabase): UserDao = db.userDao()
}