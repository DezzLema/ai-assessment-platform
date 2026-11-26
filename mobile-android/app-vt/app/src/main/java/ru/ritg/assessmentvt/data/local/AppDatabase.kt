package ru.ritg.assessmentvt.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [DialogLog::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dialogLogDao(): DialogLogDao
}