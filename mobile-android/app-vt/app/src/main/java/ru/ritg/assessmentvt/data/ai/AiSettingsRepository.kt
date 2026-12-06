package ru.ritg.assessmentvt.data.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import ru.ritg.assessmentvt.data.ai.ollama.OllamaSettings
import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.AiModelSettingEntity
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.nowMillis

private val Context.aiSettingsDataStore by preferencesDataStore(name = "ai_settings")

/**
 * Выбранная модель и параметры подключения.
 *
 * Сама выбранная модель хранится в БД (`ai_model_settings`), как требует схема;
 * в DataStore остаются только параметры соединения с Ollama (адрес и имя модели),
 * то есть конфигурация клиента, а не доменные данные.
 */
class AiSettingsRepository(
    private val context: Context,
    private val aiDao: AiDao,
    private val defaultGenerationModelId: String,
    private val defaultEvaluationModelId: String
) {
    companion object {
        val OLLAMA_BASE_URL = stringPreferencesKey("ollama_base_url")
        val OLLAMA_MODEL = stringPreferencesKey("ollama_model")
    }

    val generationModelId: Flow<String> = aiDao.observeActiveModelCode(AiPurpose.GENERATION)
        .map { code -> code ?: defaultGenerationModelId }

    val evaluationModelId: Flow<String> = aiDao.observeActiveModelCode(AiPurpose.EVALUATION)
        .map { code -> code ?: defaultEvaluationModelId }

    private val ollamaBaseUrl: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[OLLAMA_BASE_URL] ?: OllamaSettings.DEFAULT_BASE_URL
    }

    private val ollamaModel: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[OLLAMA_MODEL] ?: OllamaSettings.DEFAULT_MODEL
    }

    val ollamaSettings: Flow<OllamaSettings> = combine(ollamaBaseUrl, ollamaModel) { url, model ->
        OllamaSettings(baseUrl = url, model = model)
    }

    suspend fun setGenerationModel(modelCode: String) {
        selectModel(AiPurpose.GENERATION, modelCode)
    }

    suspend fun setEvaluationModel(modelCode: String) {
        selectModel(AiPurpose.EVALUATION, modelCode)
    }

    /** Выбор модели на задачу: прежняя активная настройка выключается. */
    private suspend fun selectModel(purpose: AiPurpose, modelCode: String) {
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

    suspend fun setOllamaBaseUrl(url: String) {
        context.aiSettingsDataStore.edit { preferences ->
            preferences[OLLAMA_BASE_URL] = url
        }
    }

    suspend fun setOllamaModel(model: String) {
        context.aiSettingsDataStore.edit { preferences ->
            preferences[OLLAMA_MODEL] = model
        }
    }
}
