package ru.ritg.assessmentritg.data.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import ru.ritg.assessmentritg.data.remote.AiModelDto
import ru.ritg.assessmentritg.data.remote.AiPayloadDto
import ru.ritg.assessmentritg.data.remote.MobileJson

private val Context.aiSettingsDataStore by preferencesDataStore(name = "ai_settings")

/**
 * Настройки ИИ.
 *
 * Модель работает в облаке за сервером (ai-agent), поэтому приложение не хранит
 * ни адреса модели, ни ключа API. Здесь лежит только зеркало серверного состояния:
 * список моделей из bootstrap/`GET /api/mobile/ai` и коды моделей, которые сервер
 * назначил для генерации вопросов и проверки ответов. Смена модели сначала уходит
 * на сервер (`PATCH /api/mobile/ai/settings`) и только после успеха пишется сюда.
 */
class AiSettingsRepository(private val context: Context) {

    companion object {
        const val PURPOSE_GENERATION = "generation"
        const val PURPOSE_EVALUATION = "evaluation"

        val GENERATION_MODEL = stringPreferencesKey("generation_model_id")
        val EVALUATION_MODEL = stringPreferencesKey("evaluation_model_id")
        val MODELS_CACHE = stringPreferencesKey("models_cache")
    }

    /** Модели, которые применяет сервер (кэш последнего ответа bootstrap/`/ai`). */
    val models: Flow<List<AiModelInfo>> = context.aiSettingsDataStore.data.map { preferences ->
        decodeModels(preferences[MODELS_CACHE])
    }

    val generationModelId: Flow<String?> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[GENERATION_MODEL]
    }

    val evaluationModelId: Flow<String?> = context.aiSettingsDataStore.data.map { preferences ->
        preferences[EVALUATION_MODEL]
    }

    /** Сохраняет список моделей и выбранные на сервере модели после синхронизации. */
    suspend fun applyServerPayload(payload: AiPayloadDto) {
        val cached = MobileJson.encodeToString(
            ListSerializer(AiModelDto.serializer()),
            payload.models
        )
        val serverCodes = payload.models.filter { it.isActive }.map { it.code }.toSet()

        context.aiSettingsDataStore.edit { preferences ->
            preferences[MODELS_CACHE] = cached

            payload.settings.forEach { setting ->
                val code = setting.modelCode.takeIf { it.isNotBlank() } ?: return@forEach
                when (setting.purpose) {
                    PURPOSE_GENERATION -> preferences[GENERATION_MODEL] = code
                    PURPOSE_EVALUATION -> preferences[EVALUATION_MODEL] = code
                }
            }

            // Код, которого больше нет на сервере, не должен оставаться выбранным.
            if (preferences[GENERATION_MODEL]?.let { it !in serverCodes } == true) {
                preferences.remove(GENERATION_MODEL)
            }
            if (preferences[EVALUATION_MODEL]?.let { it !in serverCodes } == true) {
                preferences.remove(EVALUATION_MODEL)
            }
        }
    }

    suspend fun setGenerationModel(modelCode: String) {
        context.aiSettingsDataStore.edit { preferences ->
            preferences[GENERATION_MODEL] = modelCode
        }
    }

    suspend fun setEvaluationModel(modelCode: String) {
        context.aiSettingsDataStore.edit { preferences ->
            preferences[EVALUATION_MODEL] = modelCode
        }
    }

    private fun decodeModels(raw: String?): List<AiModelInfo> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            MobileJson.decodeFromString(ListSerializer(AiModelDto.serializer()), raw)
        }.getOrDefault(emptyList())
            .filter { it.isActive }
            .map { model ->
                AiModelInfo(
                    id = model.code,
                    title = model.displayName.ifBlank { model.code },
                    description = describe(model.provider, model.modelKey)
                )
            }
    }

    private fun describe(provider: String, modelKey: String): String = listOf(provider, modelKey)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { "Модель на сервере" }
}
