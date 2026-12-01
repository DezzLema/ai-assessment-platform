package ru.ritg.assessmentvt.data.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import ru.ritg.assessmentvt.data.ai.ollama.OllamaSettings

private val Context.aiSettingsDataStore by preferencesDataStore(name = "ai_settings")

/**
 * Хранит выбранные админом модели и параметры подключения к Ollama.
 */
class AiSettingsRepository(
    private val context: Context,
    private val defaultGenerationModelId: String,
    private val defaultEvaluationModelId: String
) {
    companion object {
        val GENERATION_MODEL = stringPreferencesKey("generation_model_id")
        val EVALUATION_MODEL = stringPreferencesKey("evaluation_model_id")
        val OLLAMA_BASE_URL = stringPreferencesKey("ollama_base_url")
        val OLLAMA_MODEL = stringPreferencesKey("ollama_model")
    }

    val generationModelId: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[GENERATION_MODEL] ?: defaultGenerationModelId
    }

    val evaluationModelId: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[EVALUATION_MODEL] ?: defaultEvaluationModelId
    }

    private val ollamaBaseUrl: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[OLLAMA_BASE_URL] ?: OllamaSettings.DEFAULT_BASE_URL
    }

    private val ollamaModel: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[OLLAMA_MODEL] ?: OllamaSettings.DEFAULT_MODEL
    }

    val ollamaSettings: Flow<OllamaSettings> = combine(ollamaBaseUrl, ollamaModel) { url, model ->
        OllamaSettings(baseUrl = url, model = model)
    }

    suspend fun setGenerationModel(modelId: String) {
        context.aiSettingsDataStore.edit { preferences ->
            preferences[GENERATION_MODEL] = modelId
        }
    }

    suspend fun setEvaluationModel(modelId: String) {
        context.aiSettingsDataStore.edit { preferences ->
            preferences[EVALUATION_MODEL] = modelId
        }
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
