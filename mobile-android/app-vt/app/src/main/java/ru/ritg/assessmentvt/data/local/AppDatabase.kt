package ru.ritg.assessmentvt.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [DialogLog::class, UserEntity::class, SubjectEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dialogLogDao(): DialogLogDao
    abstract fun userDao(): UserDao
    abstract fun subjectDao(): SubjectDao
}