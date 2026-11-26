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
import ru.ritg.assessmentvt.data.local.DialogLog
import ru.ritg.assessmentvt.data.local.DialogLogDao
import ru.ritg.assessmentvt.data.model.ExamState
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Inject

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val repository: MockRepository,
    private val logDao: DialogLogDao // Внедряем DAO
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var currentDisciplineId: String = ""

    fun loadExam(disciplineId: String) {
        currentDisciplineId = disciplineId
        viewModelScope.launch {
            val questions = repository.getQuestions(disciplineId)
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
                finishExam()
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
            // СОХРАНЯЕМ ЛОГИ В БАЗУ ДАННЫХ
            _state.value.questions.forEach { question ->
                val answer = _state.value.answers[question.id] ?: "(Нет ответа)"
                val log = DialogLog(
                    disciplineId = currentDisciplineId,
                    questionId = question.id,
                    questionText = question.text,
                    userAnswer = answer
                )
                logDao.insertLog(log)
            }

            // Имитация оценки
            val fakeScore = 85
            _state.update { it.copy(isFinished = true, score = fakeScore) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}