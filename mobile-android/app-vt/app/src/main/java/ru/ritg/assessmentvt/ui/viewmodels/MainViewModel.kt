package ru.ritg.assessmentvt.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.model.Discipline
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.model.User
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Inject

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: MockRepository
) : ViewModel() {

    private val _authState = MutableStateFlow<UiState<User>>(UiState.Loading)
    val authState: StateFlow<UiState<User>> = _authState

    private val _disciplinesState = MutableStateFlow<UiState<List<Discipline>>>(UiState.Loading)
    val disciplinesState: StateFlow<UiState<List<Discipline>>> = _disciplinesState

    private val _questionsState = MutableStateFlow<UiState<List<Question>>>(UiState.Loading)
    val questionsState: StateFlow<UiState<List<Question>>> = _questionsState

    fun login(email: String, pass: String) {
        viewModelScope.launch {
            _authState.value = UiState.Loading
            val result = repository.login(email, pass)
            if (result.isSuccess) {
                _authState.value = UiState.Success(result.getOrThrow())
            } else {
                _authState.value = UiState.Error(result.exceptionOrNull()?.message ?: "Ошибка")
            }
        }
    }

    fun loadDisciplines() {
        viewModelScope.launch {
            _disciplinesState.value = UiState.Loading
            try {
                val data = repository.getDisciplines()
                _disciplinesState.value = UiState.Success(data)
            } catch (e: Exception) {
                _disciplinesState.value = UiState.Error(e.message ?: "Ошибка загрузки")
            }
        }
    }

    fun loadQuestions(disciplineId: String) {
        viewModelScope.launch {
            _questionsState.value = UiState.Loading
            try {
                val data = repository.getQuestions(disciplineId)
                _questionsState.value = UiState.Success(data)
            } catch (e: Exception) {
                _questionsState.value = UiState.Error(e.message ?: "Ошибка загрузки")
            }
        }
    }
}