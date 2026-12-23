package ru.ritg.assessmentritg.data.ai

import kotlinx.coroutines.flow.Flow
import ru.ritg.assessmentritg.data.local.AiDao
import ru.ritg.assessmentritg.data.local.AiModelSettingEntity
import ru.ritg.assessmentritg.data.local.AiPurpose
import ru.ritg.assessmentritg.data.local.nowMillis

/**
 * Выбранная модель под каждую задачу.
 *
 * Приложение не хранит параметров подключения к модели: ни адреса, ни ключа.
 * Модель работает в облаке за сервером (ai-agent), а ключ API есть только на сервере.
 * Здесь остаётся лишь зеркало серверной настройки: выбранная модель помечается
 * активной в `ai_model_settings`, чтобы экран настроек и офлайн-кэш показывали то же,
 * что и веб-админка. Сама смена модели уходит на сервер (`PATCH /api/mobile/ai/settings`).
 */
class AiSettingsRepository(private val aiDao: AiDao) {

    val generationModelId: Flow<String?> = aiDao.observeActiveModelCode(AiPurpose.GENERATION)

    val evaluationModelId: Flow<String?> = aiDao.observeActiveModelCode(AiPurpose.EVALUATION)

    suspend fun setGenerationModel(modelCode: String) {
        selectModel(AiPurpose.GENERATION, modelCode)
    }

    suspend fun setEvaluationModel(modelCode: String) {
        selectModel(AiPurpose.EVALUATION, modelCode)
    }

    /** Выбор модели на задачу: прежняя активная настройка выключается. */
    private suspend fun selectModel(purpose: AiPurpose, modelCode: String) {
        // Модель появляется в локальной таблице после bootstrap/`/api/mobile/ai`.
        val model = aiDao.modelByCode(modelCode) ?: return
        val now = nowMillis()
        aiDao.deactivateSettings(purpose, now)
        aiDao.insertSetting(
            AiModelSettingEntity(
                purpose = purpose,
                modelId = model.id,
                isActive = true,
                createdAt = now,
                updatedAt = now
            )
        )
    }
}
