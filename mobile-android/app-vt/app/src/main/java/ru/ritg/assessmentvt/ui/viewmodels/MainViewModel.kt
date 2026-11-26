package ru.ritg.assessmentvt.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.model.Discipline
import ru.ritg.assessmentvt.data.model.Material
import ru.ritg.assessmentvt.data.repository.MockRepository
import javax.inject.Inject

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: MockRepository,
    private val userDao: UserDao,
    private val subjectDao: SubjectDao // Внедряем SubjectDao
) : ViewModel() {

    private val _currentUser = MutableStateFlow<UserEntity?>(null)
    val currentUser: StateFlow<UserEntity?> = _currentUser

    private val _loginState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val loginState: StateFlow<UiState<Unit>> = _loginState

    private val _registerState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val registerState: StateFlow<UiState<Unit>> = _registerState

    private val _disciplinesState = MutableStateFlow<UiState<List<Discipline>>>(UiState.Loading)
    val disciplinesState: StateFlow<UiState<List<Discipline>>> = _disciplinesState

    fun login(email: String, pass: String) {
        viewModelScope.launch {
            _loginState.value = UiState.Loading
            val user = userDao.login(email, pass)
            if (user != null) {
                _currentUser.value = user
                _loginState.value = UiState.Success(Unit)
            } else {
                _loginState.value = UiState.Error("Неверный логин или пароль")
            }
        }
    }

    fun register(fullName: String, direction: String, email: String, pass: String, role: String = "STUDENT") {
        viewModelScope.launch {
            _registerState.value = UiState.Loading
            val existingUser = userDao.getUserByEmail(email)
            if (existingUser != null) {
                _registerState.value = UiState.Error("Пользователь с такой почтой уже существует")
                return@launch
            }
            val newUser = UserEntity(fullName = fullName, direction = direction, email = email, password = pass, role = role)
            userDao.insertUser(newUser)
            _registerState.value = UiState.Success(Unit)
        }
    }

    fun loadDisciplines() {
        viewModelScope.launch {
            _disciplinesState.value = UiState.Loading
            try {
                val subjectsFromDb = subjectDao.getAllSubjects()
                // Конвертируем SubjectEntity в Discipline для UI
                val disciplines = subjectsFromDb.map { subject ->
                    Discipline(
                        id = subject.id.toString(),
                        title = subject.title,
                        description = subject.description,
                        deadline = subject.deadline,
                        timeLimitMinutes = subject.timeLimitMinutes,
                        questionsCount = subject.questionsCount,
                        bestScore = null, // Пока нет статистики
                        status = "AVAILABLE",
                        materials = emptyList()
                    )
                }
                _disciplinesState.value = UiState.Success(disciplines)
            } catch (e: Exception) {
                _disciplinesState.value = UiState.Error(e.message ?: "Ошибка загрузки")
            }
        }
    }
}