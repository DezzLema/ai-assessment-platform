package ru.ritg.assessmentvt.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.model.ExamState
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Inject

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val repository: MockRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    private var timerJob: Job? = null

    fun loadExam(disciplineId: String) {
        viewModelScope.launch {
            val questions = repository.getQuestions(disciplineId)
            // Для теста ставим 20 минут (1200 секунд)
            _state.update { it.copy(questions = questions, timeLeftSeconds = 1200) }
            startTimer()
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (_state.value.timeLeftSeconds > 0 && !_state.value.isFinished) {
                delay(1000L)
                _state.update { it.copy(timeLeftSeconds = it.timeLeftSeconds - 1) }
            }
            if (_state.value.timeLeftSeconds <= 0) {
                finishExam() // Время вышло, завершаем автоматически
            }
        }
    }

    fun updateAnswer(text: String) {
        val currentQuestion = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        _state.update {
            it.copy(answers = it.answers + (currentQuestion.id to text))
        }
    }

    fun nextQuestion() {
        val currentIndex = _state.value.currentQuestionIndex
        if (currentIndex < _state.value.questions.size - 1) {
            _state.update { it.copy(currentQuestionIndex = currentIndex + 1) }
        }
    }

    fun skipQuestion() {
        nextQuestion()
    }

    fun goToQuestion(index: Int) {
        _state.update { it.copy(currentQuestionIndex = index) }
    }

    fun finishExam() {
        timerJob?.cancel()
        viewModelScope.launch {
            // Здесь можно отправить ответы на сервер (пока просто фейк)
            // val score = repository.submitAnswers(...)
            val fakeScore = 85
            _state.update { it.copy(isFinished = true, score = fakeScore) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}