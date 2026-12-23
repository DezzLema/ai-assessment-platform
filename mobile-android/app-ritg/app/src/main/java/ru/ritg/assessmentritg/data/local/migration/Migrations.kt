package ru.ritg.assessmentritg.data.local.migration

import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Миграция 9 → 10: переход с локальных таблиц прототипа на каноническую схему
 * (docs/database-schema.md). Данные пользователей, предметов, вопросов, попыток,
 * материалов и разборов ответов переносятся, старые таблицы удаляются.
 */
fun MIGRATION_9_10(context: Context): Migration = Migration9To10(context)

/**
 * Миграция 10 → 11: отметка отправки завершённой попытки на сервер.
 * Старые попытки остаются неотправленными; они уйдут при следующем запуске.
 */
val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `attempts` ADD COLUMN `syncedAt` INTEGER")
    }
}

/**
 * Миграция 11 → 12: сколько вопросов реально есть в тесте. Нужно, чтобы
 * студент не видел пустые тесты, а админка продолжала показывать предметы.
 */
val MIGRATION_11_12: Migration = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `assessments` ADD COLUMN `questionsTotal` INTEGER NOT NULL DEFAULT 0"
        )
    }
}

/** Миграция 12 → 13: флаг теста по умолчанию, чтобы не показывать его студенту. */
val MIGRATION_12_13: Migration = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `assessments` ADD COLUMN `isDefault` INTEGER NOT NULL DEFAULT 0"
        )
    }
}
