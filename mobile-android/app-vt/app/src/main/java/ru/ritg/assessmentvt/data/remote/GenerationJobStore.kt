package ru.ritg.assessmentvt.data.remote

import android.content.Context

// Хранит jobId последней генерации по предмету в ключе generation_job_<subjectId>.
// Нужен, чтобы после закрытия диалога или перезапуска приложение вспомнило про
// задание и продолжило опрос: сама генерация идёт на сервере.
class GenerationJobStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun jobId(subjectId: String): String? =
        prefs.getString(key(subjectId), null)?.takeIf { it.isNotBlank() }

    fun save(subjectId: String, jobId: String) {
        if (jobId.isBlank()) return
        prefs.edit().putString(key(subjectId), jobId).apply()
    }

    fun clear(subjectId: String) {
        prefs.edit().remove(key(subjectId)).apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    // Предметы с сохранённым заданием: опрос восстанавливается при старте экрана.
    fun subjectIds(): List<String> = prefs.all.keys
        .filter { it.startsWith(PREFIX) }
        .map { it.removePrefix(PREFIX) }
        .filter { it.isNotBlank() }

    private fun key(subjectId: String): String = PREFIX + subjectId

    private companion object {
        const val PREFS_NAME = "generation_jobs"
        const val PREFIX = "generation_job_"
    }
}
