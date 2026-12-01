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
import javax.inject.Inject

data class AiSettingsUiState(
    val generationModelId: String = "",
    val evaluationModelId: String = "",
    val generationModels: List<AiModelInfo> = emptyList(),
    val evaluationModels: List<AiModelInfo> = emptyList()
)

@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val repository: AiSettingsRepository,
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
    }

    fun setGenerationModel(modelId: String) {
        viewModelScope.launch {
            repository.setGenerationModel(modelId)
        }
    }

    fun setEvaluationModel(modelId: String) {
        viewModelScope.launch {
            repository.setEvaluationModel(modelId)
        }
    }
}
