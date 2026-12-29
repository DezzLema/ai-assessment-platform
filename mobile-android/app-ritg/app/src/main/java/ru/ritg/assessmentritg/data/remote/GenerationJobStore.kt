package ru.ritg.assessmentritg.data.remote

import android.content.Context

// Хранит jobId последней генерации по каждому предмету.
// После перезапуска приложение вспоминает задание и продолжает опрос статуса.
class GenerationJobStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Сохранённое задание предмета.
    fun jobId(subjectId: String): String? =
        prefs.getString(key(subjectId), null)?.takeIf { it.isNotBlank() }

    // Запоминает задание предмета.
    fun save(subjectId: String, jobId: String) {
        if (jobId.isBlank()) return
        prefs.edit().putString(key(subjectId), jobId).apply()
    }

    // Забывает задание предмета.
    fun clear(subjectId: String) {
        prefs.edit().remove(key(subjectId)).apply()
    }

    // Очищает все сохранённые задания.
    fun clearAll() {
        prefs.edit().clear().apply()
    }

    // Предметы с сохранённым заданием.
    fun subjectIds(): List<String> = prefs.all.keys
        .filter { it.startsWith(PREFIX) }
        .map { it.removePrefix(PREFIX) }
        .filter { it.isNotBlank() }

    // Ключ настройки для предмета.
    private fun key(subjectId: String): String = PREFIX + subjectId

    private companion object {
        const val PREFS_NAME = "generation_jobs"
        const val PREFIX = "generation_job_"
    }
}
