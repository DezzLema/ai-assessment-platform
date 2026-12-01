package ru.ritg.assessmentritg.data.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aiSettingsDataStore by preferencesDataStore(name = "ai_settings")

/** Хранит выбранные админом модели для генерации вопросов и проверки ответов. */
class AiSettingsRepository(
    private val context: Context,
    private val defaultGenerationModelId: String,
    private val defaultEvaluationModelId: String
) {
    companion object {
        val GENERATION_MODEL = stringPreferencesKey("generation_model_id")
        val EVALUATION_MODEL = stringPreferencesKey("evaluation_model_id")
    }

    val generationModelId: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[GENERATION_MODEL] ?: defaultGenerationModelId
    }

    val evaluationModelId: Flow<String> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[EVALUATION_MODEL] ?: defaultEvaluationModelId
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
}
