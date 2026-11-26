package ru.ritg.assessmentvt.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [DialogLog::class, UserEntity::class, SubjectEntity::class, QuestionEntity::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dialogLogDao(): DialogLogDao
    abstract fun userDao(): UserDao
    abstract fun subjectDao(): SubjectDao
}