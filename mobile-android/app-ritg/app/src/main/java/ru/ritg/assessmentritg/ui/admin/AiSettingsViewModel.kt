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
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject

data class AiSettingsUiState(
    val generationModelId: String? = null,
    val evaluationModelId: String? = null,
    val models: List<AiModelInfo> = emptyList(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    /** Выбирать можно только модели, которые прислал сервер. */
    val canEdit: Boolean = false,
    val error: String? = null,
    val status: String? = null
)

/**
 * Настройки ИИ.
 *
 * Модель работает в облаке за сервером: список моделей и выбранные значения приходят
 * из bootstrap/`GET /api/mobile/ai`, смена модели уходит на сервер
 * (`PATCH /api/mobile/ai/settings`) и только после успеха зеркалится локально.
 * Приложение не хранит ни адреса модели, ни ключа API.
 */
@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val repository: AiSettingsRepository,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _state = MutableStateFlow(AiSettingsUiState())
    val state: StateFlow<AiSettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.models.collect { models ->
                _state.update { it.copy(models = models, canEdit = models.isNotEmpty()) }
            }
        }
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

    /** Обновляет список моделей с сервера; без сети показывает кэш последнего ответа. */
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }

            if (mobileSync.hasSession()) {
                when (val remote = mobileSync.pullAi()) {
                    is RemoteResult.Failure -> _state.update { it.copy(error = remote.message) }
                    else -> Unit
                }
            }

            _state.update { it.copy(isLoading = false) }
        }
    }

    fun setGenerationModel(modelCode: String) {
        viewModelScope.launch {
            if (!saveOnServer(AiSettingsRepository.PURPOSE_GENERATION, modelCode)) {
                return@launch
            }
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
            if (!saveOnServer(AiSettingsRepository.PURPOSE_EVALUATION, modelCode)) {
                return@launch
            }
            _state.update {
                it.copy(
                    evaluationModelId = modelCode,
                    status = "Модель проверки сохранена на сервере"
                )
            }
        }
    }

    /** Смена модели авторитетна только на сервере: локально пишем лишь после успеха. */
    private suspend fun saveOnServer(purpose: String, modelCode: String): Boolean {
        _state.update { it.copy(isSaving = true, error = null, status = null) }
        return when (val result = mobileSync.setAiModel(purpose, modelCode)) {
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
