package ru.ritg.assessmentritg.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        DialogLog::class,
        UserEntity::class,
        SubjectEntity::class,
        QuestionEntity::class,
        AttemptEntity::class,
        MaterialEntity::class,
        DirectionEntity::class,
        ExamProgressEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dialogLogDao(): DialogLogDao
    abstract fun userDao(): UserDao
    abstract fun subjectDao(): SubjectDao
    abstract fun attemptDao(): AttemptDao
    abstract fun materialDao(): MaterialDao
    abstract fun directionDao(): DirectionDao
    abstract fun examProgressDao(): ExamProgressDao
}
