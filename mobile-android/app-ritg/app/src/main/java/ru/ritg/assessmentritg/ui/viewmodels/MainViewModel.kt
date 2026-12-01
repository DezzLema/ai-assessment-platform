package ru.ritg.assessmentritg.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Discipline
import ru.ritg.assessmentritg.data.model.Material
import javax.inject.Inject

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val userDao: UserDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val sessionManager: SessionManager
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
            val user = userDao.login(email.trim(), pass)
            if (user != null) {
                sessionManager.saveSession(user.id, user.email, user.fullName)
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
            val normalizedEmail = email.trim()

            if (fullName.isBlank()) {
                _registerState.value = UiState.Error("Укажите ФИО")
                return@launch
            }
            if (!normalizedEmail.contains("@") || normalizedEmail.length < 5) {
                _registerState.value = UiState.Error("Укажите корректную корпоративную почту")
                return@launch
            }
            if (pass.length < 4) {
                _registerState.value = UiState.Error("Пароль должен быть не короче 4 символов")
                return@launch
            }

            val existingUser = userDao.getUserByEmail(normalizedEmail)
            if (existingUser != null) {
                _registerState.value = UiState.Error("Пользователь с такой почтой уже существует")
                return@launch
            }
            val newUser = UserEntity(
                fullName = fullName.trim(),
                direction = direction,
                email = normalizedEmail,
                password = pass,
                role = role
            )
            val newId = userDao.insertUser(newUser)
            val savedUser = newUser.copy(id = newId.toInt())
            sessionManager.saveSession(savedUser.id, savedUser.email, savedUser.fullName)
            _currentUser.value = savedUser
            _registerState.value = UiState.Success(Unit)
        }
    }

    /**
     * Восстанавливает пользователя из БД по сохранённой сессии.
     * Если пользователь был удалён администратором, сессия очищается.
     */
    suspend fun restoreSession(): UserEntity? {
        val savedId = sessionManager.userId.first()
        val savedEmail = sessionManager.userEmail.first()

        val user = when {
            savedId > 0 -> userDao.getUserById(savedId)
            savedEmail.isNotBlank() -> userDao.getUserByEmail(savedEmail)
            else -> null
        }

        _currentUser.value = user
        if (user == null) {
            sessionManager.clearSession()
        }
        return user
    }

    suspend fun logout() {
        sessionManager.clearSession()
        _currentUser.value = null
    }

    fun loadDisciplines() {
        viewModelScope.launch {
            _disciplinesState.value = UiState.Loading
            try {
                val subjectsFromDb = subjectDao.getAllSubjects()
                val userId = sessionManager.userId.first()
                // Конвертируем SubjectEntity в Discipline для UI
                val disciplines = subjectsFromDb.map { subject ->
                    Discipline(
                        id = subject.id.toString(),
                        title = subject.title,
                        description = subject.description,
                        deadline = subject.deadline,
                        timeLimitMinutes = subject.timeLimitMinutes,
                        questionsCount = subject.questionsCount,
                        bestScore = if (userId > 0) {
                            attemptDao.getBestScore(userId, subject.id)
                        } else {
                            null
                        },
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
