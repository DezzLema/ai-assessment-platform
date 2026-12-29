package ru.ritg.assessmentvt.data.local.migration

import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// Миграция 9 → 10: с локальных таблиц прототипа на каноническую схему.
// Данные переносим, старые таблицы удаляем.
fun MIGRATION_9_10(context: Context): Migration = Migration9To10(context)

// Миграция 10 → 11: отметка отправки попытки на сервер. Старые попытки
// остаются неотправленными и уйдут при следующем запуске.
val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `attempts` ADD COLUMN `syncedAt` INTEGER")
    }
}

// Миграция 11 → 12: число вопросов в тесте, чтобы студент не видел пустые тесты.
val MIGRATION_11_12: Migration = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `assessments` ADD COLUMN `questionsTotal` INTEGER NOT NULL DEFAULT 0"
        )
    }
}

// Миграция 12 → 13: флаг теста по умолчанию, студенту его не показываем.
val MIGRATION_12_13: Migration = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `assessments` ADD COLUMN `isDefault` INTEGER NOT NULL DEFAULT 0"
        )
    }
}
