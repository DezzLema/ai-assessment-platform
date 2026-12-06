package ru.ritg.assessmentvt.data.local.migration

import android.content.Context
import androidx.room.migration.Migration

/**
 * Миграция 9 → 10: переход с локальных таблиц прототипа на каноническую схему
 * (docs/database-schema.md). Данные пользователей, предметов, вопросов, попыток,
 * материалов и разборов ответов переносятся, старые таблицы удаляются.
 */
fun MIGRATION_9_10(context: Context): Migration = Migration9To10(context)
