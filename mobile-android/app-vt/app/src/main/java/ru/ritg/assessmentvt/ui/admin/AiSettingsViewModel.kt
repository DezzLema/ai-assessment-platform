package ru.ritg.assessmentvt.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.ai.AiModelInfo
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.ollama.OllamaClient
import ru.ritg.assessmentvt.data.ai.ollama.OllamaSettings
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.repository.MobileSyncRepository
import ru.ritg.assessmentvt.data.repository.RemoteResult
import javax.inject.Inject

data class AiSettingsUiState(
    val generationModelId: String = "",
    val evaluationModelId: String = "",
    val generationModels: List<AiModelInfo> = emptyList(),
    val evaluationModels: List<AiModelInfo> = emptyList(),
    val ollamaBaseUrl: String = OllamaSettings.DEFAULT_BASE_URL,
    val ollamaModel: String = OllamaSettings.DEFAULT_MODEL,
    val checking: Boolean = false,
    val connectionStatus: String? = null,
    val connectionOk: Boolean = false
)

@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val repository: AiSettingsRepository,
    private val ollamaClient: OllamaClient,
    private val mobileSync: MobileSyncRepository,
    registry: AiModelRegistry
) : ViewModel() {

    private val _state = MutableStateFlow(
        AiSettingsUiState(
            generationModelId = registry.defaultGenerationModelId,
            evaluationModelId = registry.defaultEvaluationModelId,
            generationModels = registry.generationModels,
            evaluationModels = registry.evaluationModels
        )
    )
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
        viewModelScope.launch {
            repository.ollamaSettings.collect { settings ->
                _state.update {
                    it.copy(
                        ollamaBaseUrl = settings.baseUrl,
                        ollamaModel = settings.model
                    )
                }
            }
        }
    }

    fun setGenerationModel(modelId: String) {
        viewModelScope.launch {
            when (val remote = mobileSync.setAiModel(AiPurpose.GENERATION, modelId)) {
                is RemoteResult.Failure -> {
                    _state.update { it.copy(connectionStatus = remote.message) }
                    return@launch
                }

                else -> Unit
            }
            repository.setGenerationModel(modelId)
        }
    }

    fun setEvaluationModel(modelId: String) {
        viewModelScope.launch {
            when (val remote = mobileSync.setAiModel(AiPurpose.EVALUATION, modelId)) {
                is RemoteResult.Failure -> {
                    _state.update { it.copy(connectionStatus = remote.message) }
                    return@launch
                }

                else -> Unit
            }
            repository.setEvaluationModel(modelId)
        }
    }

    fun setOllamaBaseUrl(url: String) {
        _state.update { it.copy(ollamaBaseUrl = url, connectionStatus = null) }
        viewModelScope.launch { repository.setOllamaBaseUrl(url) }
    }

    fun setOllamaModel(model: String) {
        _state.update { it.copy(ollamaModel = model, connectionStatus = null) }
        viewModelScope.launch { repository.setOllamaModel(model) }
    }

    fun checkConnection() {
        val baseUrl = _state.value.ollamaBaseUrl
        val model = _state.value.ollamaModel

        viewModelScope.launch {
            _state.update { it.copy(checking = true, connectionStatus = null) }
            try {
                val models = ollamaClient.listModels(baseUrl)
                val status = when {
                    models.isEmpty() -> "Сервер отвечает, но моделей не найдено"
                    modelMissing(models, model) ->
                        "Подключено, но модели «$model» нет. Доступно: " +
                            models.take(3).joinToString(", ")
                    else -> "Подключено, модель «$model» доступна"
                }
                _state.update {
                    it.copy(
                        checking = false,
                        connectionStatus = status,
                        connectionOk = models.isNotEmpty() && !modelMissing(models, model)
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        checking = false,
                        connectionStatus = e.message ?: "Не удалось подключиться к Ollama",
                        connectionOk = false
                    )
                }
            }
        }
    }

    private fun modelMissing(models: List<String>, model: String): Boolean =
        models.none { name -> name == model || name == "$model:latest" || name.startsWith("$model:") }
}
