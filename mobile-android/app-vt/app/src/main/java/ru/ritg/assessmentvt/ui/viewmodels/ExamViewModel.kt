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
import ru.ritg.assessmentvt.data.repository.AnswerEvaluator
import ru.ritg.assessmentvt.data.repository.EvaluationResult
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Inject

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val repository: MockRepository,
    private val logDao: DialogLogDao,
    private val evaluator: AnswerEvaluator // <-- Внедряем наш интерфейс ИИ
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    // Состояние для результата проверки ответа ИИ
    private val _evaluationState = MutableStateFlow<EvaluationResult?>(null)
    val evaluationState: StateFlow<EvaluationResult?> = _evaluationState

    // Состояние загрузки (крутилка, пока ИИ думает)
    private val _isEvaluating = MutableStateFlow(false)
    val isEvaluating: StateFlow<Boolean> = _isEvaluating.asStateFlow()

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
        // При вводе нового текста сбрасываем предыдущий результат проверки
        _evaluationState.value = null
    }

    fun checkCurrentAnswer() {
        val currentQuestion = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        val answer = _state.value.answers[currentQuestion.id] ?: ""

        if (answer.isBlank()) return

        viewModelScope.launch {
            _isEvaluating.value = true
            _evaluationState.value = null

            // Вызов "ИИ" (пока заглушки)
            val result = evaluator.evaluate(currentQuestion, answer)

            _evaluationState.value = result
            _isEvaluating.value = false
        }
    }

    fun nextQuestion() {
        val currentIndex = _state.value.currentQuestionIndex
        if (currentIndex < _state.value.questions.size - 1) {
            _state.update { it.copy(currentQuestionIndex = currentIndex + 1) }
            _evaluationState.value = null // Сбрасываем фидбек при переходе
        }
    }

    fun skipQuestion() {
        nextQuestion()
    }

    fun goToQuestion(index: Int) {
        _state.update { it.copy(currentQuestionIndex = index) }
        _evaluationState.value = null // Сбрасываем фидбек при переходе
    }

    fun finishExam() {
        timerJob?.cancel()
        viewModelScope.launch {
            // Сохраняем логи в базу данных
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

            // Имитация общей оценки за тест
            val fakeScore = 85
            _state.update { it.copy(isFinished = true, score = fakeScore) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}