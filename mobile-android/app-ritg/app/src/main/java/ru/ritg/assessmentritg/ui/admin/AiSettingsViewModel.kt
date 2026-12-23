package ru.ritg.assessmentritg.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.ai.AiModelInfo
import ru.ritg.assessmentritg.data.ai.AiModelRegistry
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.local.AiDao
import ru.ritg.assessmentritg.data.local.AiPurpose
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject

data class AiSettingsUiState(
    val generationModelId: String? = null,
    val evaluationModelId: String? = null,
    val generationModels: List<AiModelInfo> = emptyList(),
    val evaluationModels: List<AiModelInfo> = emptyList(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isSavingKey: Boolean = false,
    /** Выбирать можно только модели, которые прислал сервер. */
    val canEdit: Boolean = false,
    val hasApiKey: Boolean = false,
    val apiKeyHint: String? = null,
    val error: String? = null,
    val status: String? = null
)

/**
 * Настройки ИИ.
 *
 * Список моделей и выбранная модель приходят с сервера (bootstrap/`GET /api/mobile/ai`),
 * смена модели уходит на сервер (`PATCH /api/mobile/ai/settings`). Приложение не хранит
 * ни адреса модели, ни ключа API: модель работает в облаке, ключ живёт на сервере.
 */
@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val repository: AiSettingsRepository,
    private val mobileSync: MobileSyncRepository,
    private val aiDao: AiDao,
    private val registry: AiModelRegistry
) : ViewModel() {

    private val _state = MutableStateFlow(AiSettingsUiState())
    val state: StateFlow<AiSettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.generationModelId.collect { modelId ->
                _state.update { it.copy(generationModelId = modelId) }
            }
        }
        viewModelScope.launch {
            repository.evaluationModelId.collect { modelId ->
                _state.update { it.copy(evaluationModelId = modelId) }
            }
        }
        load()
    }

    /** Обновляет список моделей с сервера; без сети показывает локальное зеркало. */
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }

            if (mobileSync.hasSession()) {
                when (val remote = mobileSync.pullAi()) {
                    is RemoteResult.Failure -> _state.update { it.copy(error = remote.message) }
                    else -> Unit
                }
                when (val status = mobileSync.aiKeyStatus()) {
                    is RemoteResult.Success -> _state.update {
                        it.copy(
                            hasApiKey = status.value.hasApiKey,
                            apiKeyHint = status.value.apiKeyHint
                        )
                    }
                    else -> Unit
                }
            }

            refreshFromDatabase()
            _state.update { it.copy(isLoading = false) }
        }
    }

    private suspend fun refreshFromDatabase() {
        val models = aiDao.activeModels().map { model ->
            AiModelInfo(
                id = model.code,
                title = model.displayName.ifBlank { model.code },
                description = describe(model.provider, model.modelKey)
            )
        }
        val fromServer = models.isNotEmpty()
        val generationId = aiDao.activeModelCode(AiPurpose.GENERATION)
        val evaluationId = aiDao.activeModelCode(AiPurpose.EVALUATION)

        _state.update { current ->
            current.copy(
                // Без ответа сервера показываем только подписи из реестра:
                // выбирать модели, которых нет на сервере, нельзя.
                generationModels = if (fromServer) models else registry.generationModels,
                evaluationModels = if (fromServer) models else registry.evaluationModels,
                canEdit = fromServer,
                generationModelId = generationId ?: current.generationModelId
                    ?: models.firstOrNull()?.id ?: registry.defaultGenerationModelId,
                evaluationModelId = evaluationId ?: current.evaluationModelId
                    ?: models.firstOrNull()?.id ?: registry.defaultEvaluationModelId
            )
        }
    }

    private fun describe(provider: String, modelKey: String): String = listOf(provider, modelKey)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { "Модель на сервере" }

    /** Сохраняет ключ на сервере; клиент его больше не хранит и не показывает. */
    fun saveApiKey(apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isBlank()) {
            _state.update { it.copy(error = "Введите API-ключ") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSavingKey = true, error = null, status = null) }
            when (val result = mobileSync.setAiApiKey(clean)) {
                is RemoteResult.Failure -> _state.update {
                    it.copy(isSavingKey = false, error = result.message)
                }
                is RemoteResult.Skipped -> _state.update {
                    it.copy(isSavingKey = false, error = "Нет связи с сервером. Войдите и повторите.")
                }
                is RemoteResult.Success -> {
                    load()
                    _state.update {
                        it.copy(isSavingKey = false, status = "API-ключ сохранён на сервере")
                    }
                }
            }
        }
    }

    fun clearApiKey() {
        viewModelScope.launch {
            _state.update { it.copy(isSavingKey = true, error = null, status = null) }
            when (val result = mobileSync.setAiApiKey("")) {
                is RemoteResult.Failure -> _state.update {
                    it.copy(isSavingKey = false, error = result.message)
                }
                is RemoteResult.Skipped -> _state.update {
                    it.copy(isSavingKey = false, error = "Нет связи с сервером. Войдите и повторите.")
                }
                is RemoteResult.Success -> {
                    load()
                    _state.update {
                        it.copy(isSavingKey = false, status = "API-ключ удалён")
                    }
                }
            }
        }
    }

    fun setGenerationModel(modelCode: String) {
        viewModelScope.launch {
            if (!saveOnServer(AiPurpose.GENERATION, modelCode)) return@launch
            repository.setGenerationModel(modelCode)
            _state.update {
                it.copy(
                    generationModelId = modelCode,
                    status = "Модель генерации сохранена на сервере"
                )
            }
        }
    }

    fun setEvaluationModel(modelCode: String) {
        viewModelScope.launch {
            if (!saveOnServer(AiPurpose.EVALUATION, modelCode)) return@launch
            repository.setEvaluationModel(modelCode)
            _state.update {
                it.copy(
                    evaluationModelId = modelCode,
                    status = "Модель проверки сохранена на сервере"
                )
            }
        }
    }

    /** Смена модели авторитетна только на сервере: локально пишем лишь после успеха. */
    private suspend fun saveOnServer(purpose: AiPurpose, modelCode: String): Boolean {
        _state.update { it.copy(isSaving = true, error = null, status = null) }
        val result = mobileSync.setAiModel(purpose, modelCode)
        return when (result) {
            is RemoteResult.Failure -> {
                _state.update { it.copy(isSaving = false, error = result.message) }
                false
            }

            is RemoteResult.Skipped -> {
                _state.update {
                    it.copy(
                        isSaving = false,
                        error = "Нет связи с сервером. Войдите и повторите."
                    )
                }
                false
            }

            is RemoteResult.Success -> {
                _state.update { it.copy(isSaving = false) }
                true
            }
        }
    }
}
