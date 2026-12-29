package ru.ritg.assessmentvt.data.ai

import kotlinx.coroutines.flow.Flow
import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.AiModelSettingEntity
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.nowMillis

// Какая модель выбрана под каждую задачу.
// Приложение не хранит параметров подключения: ни адреса, ни ключа, они есть только
// на сервере. Локально лежит зеркало серверной настройки, чтобы экран настроек
// и офлайн-кэш показывали то же, что веб-админка. Смена модели уходит на сервер.
class AiSettingsRepository(private val aiDao: AiDao) {

    val generationModelId: Flow<String?> = aiDao.observeActiveModelCode(AiPurpose.GENERATION)

    val evaluationModelId: Flow<String?> = aiDao.observeActiveModelCode(AiPurpose.EVALUATION)

    // Выбирает модель для генерации вопросов.
    suspend fun setGenerationModel(modelCode: String) {
        selectModel(AiPurpose.GENERATION, modelCode)
    }

    // Выбирает модель для проверки ответов.
    suspend fun setEvaluationModel(modelCode: String) {
        selectModel(AiPurpose.EVALUATION, modelCode)
    }

    // Переключает модель на задачу, прежнюю активную настройку выключает.
    private suspend fun selectModel(purpose: AiPurpose, modelCode: String) {
        // Модель попадает в локальную таблицу только после bootstrap.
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
