package ru.ritg.assessmentvt.data.ai

import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.PromptVersionEntity

/**
 * Промпты читаются из БД (`prompt_templates` / `prompt_versions`), как требует схема.
 * Если для кода нет активной версии, используется встроенный текст — приложение
 * не должно зависеть от того, заполнен ли seed.
 */
class PromptRepository(private val aiDao: AiDao) {

    suspend fun activeVersion(code: String): PromptVersionEntity? =
        runCatching { aiDao.activeVersionByCode(code) }.getOrNull()

    suspend fun body(code: String): String? =
        activeVersion(code)?.body?.takeIf { it.isNotBlank() }
}
