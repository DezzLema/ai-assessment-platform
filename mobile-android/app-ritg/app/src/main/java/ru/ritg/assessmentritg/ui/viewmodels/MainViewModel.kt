package ru.ritg.assessmentritg.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Discipline
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject

sealed interface UiState<out T> {
    data object Idle : UiState<Nothing>
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val userDao: UserDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val directionDao: DirectionDao,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    /** Данные регистрации, ожидающие код подтверждения с сервера. */
    private data class PendingRegistration(
        val fullName: String,
        val direction: String,
        val email: String,
        val password: String
    )

    private var pendingRegistration: PendingRegistration? = null

    private val _currentUser = MutableStateFlow<UserEntity?>(null)
    val currentUser: StateFlow<UserEntity?> = _currentUser

    private val _loginState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val loginState: StateFlow<UiState<Unit>> = _loginState

    private val _registerState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val registerState: StateFlow<UiState<Unit>> = _registerState

    /** true — код отправлен, UI показывает поле ввода кода и кнопку подтверждения. */
    private val _codeRequested = MutableStateFlow(false)
    val codeRequested: StateFlow<Boolean> = _codeRequested

    /** В dev-режиме сервер возвращает код в ответе — подставляем его в подсказку. */
    private val _debugCode = MutableStateFlow<String?>(null)
    val debugCode: StateFlow<String?> = _debugCode

    private val _disciplinesState = MutableStateFlow<UiState<List<Discipline>>>(UiState.Loading)
    val disciplinesState: StateFlow<UiState<List<Discipline>>> = _disciplinesState

    /** Направления из серверного справочника (экран регистрации). */
    private val _directionTitles = MutableStateFlow<List<String>>(emptyList())
    val directionTitles: StateFlow<List<String>> = _directionTitles

    init {
        viewModelScope.launch { refreshDirectionTitles() }
    }

    private suspend fun refreshDirectionTitles() {
        _directionTitles.value = directionDao.getAll().map { it.title }.filter { it.isNotBlank() }
    }

    /**
     * Вход. Сначала сервер (общая учётная запись с веб-версией), локальный кэш — только
     * если сервер недоступен по сети. Ошибку валидации/авторизации сервера показываем как есть.
     */
    fun login(email: String, pass: String) {
        viewModelScope.launch {
            _loginState.value = UiState.Loading

            when (val remote = mobileSync.login(email, pass)) {
                is RemoteResult.Success -> {
                    _currentUser.value = remote.value
                    _loginState.value = UiState.Success(Unit)
                    return@launch
                }

                is RemoteResult.Failure -> {
                    if (!remote.network) {
                        _loginState.value = UiState.Error(remote.message)
                        return@launch
                    }
                    // Сервер недоступен — пробуем локальный кэш (офлайн-режим).
                }

                is RemoteResult.Skipped -> Unit
            }

            val user = userDao.login(email.trim(), pass)
            if (user != null) {
                sessionManager.saveSession(user.id, user.email, user.fullName)
                _currentUser.value = user
                _loginState.value = UiState.Success(Unit)
            } else {
                _loginState.value = UiState.Error(
                    "Нет связи с сервером. Вход возможен только для учётных записей, " +
                        "сохранённых на этом устройстве."
                )
            }
        }
    }

    /** Шаг 1 регистрации: запрос кода на почту (аккаунт создаётся сервером на шаге 2). */
    fun register(
        fullName: String,
        direction: String,
        email: String,
        pass: String,
        role: String = "STUDENT"
    ) {
        viewModelScope.launch {
            _registerState.value = UiState.Loading
            _debugCode.value = null

            val normalizedEmail = email.trim()

            if (fullName.isBlank()) {
                _registerState.value = UiState.Error("Укажите ФИО")
                return@launch
            }
            if (!normalizedEmail.contains("@") || normalizedEmail.length < 5) {
                _registerState.value = UiState.Error("Укажите корректную корпоративную почту")
                return@launch
            }
            if (pass.length < 8) {
                _registerState.value = UiState.Error("Пароль должен быть не короче 8 символов")
                return@launch
            }
            if (userDao.getUserByEmail(normalizedEmail) != null) {
                _registerState.value = UiState.Error(
                    "Пользователь с такой почтой уже существует"
                )
                return@launch
            }

            pendingRegistration = PendingRegistration(
                fullName = fullName.trim(),
                direction = direction,
                email = normalizedEmail,
                password = pass
            )

            when (val remote = mobileSync.requestRegistrationCode(normalizedEmail)) {
                is RemoteResult.Success -> {
                    _codeRequested.value = true
                    _debugCode.value = remote.value.debugCode
                    // Регистрация ещё не завершена: ждём код, навигацию не запускаем.
                    _registerState.value = UiState.Idle
                }

                is RemoteResult.Failure -> {
                    if (!remote.network) {
                        pendingRegistration = null
                        _registerState.value = UiState.Error(remote.message)
                        return@launch
                    }
                    // Сервер недоступен — создаём локальную учётную запись (офлайн-режим).
                    registerLocally(fullName, direction, normalizedEmail, pass, role)
                }

                is RemoteResult.Skipped -> registerLocally(
                    fullName,
                    direction,
                    normalizedEmail,
                    pass,
                    role
                )
            }
        }
    }

    /** Шаг 2 регистрации: код + ФИО/пароль → общий аккаунт на сервере. */
    fun verifyRegistrationCode(code: String) {
        val pending = pendingRegistration
        if (pending == null) {
            _registerState.value = UiState.Error("Начните регистрацию заново")
            return
        }
        if (code.isBlank()) {
            _registerState.value = UiState.Error("Введите код из письма")
            return
        }

        viewModelScope.launch {
            _registerState.value = UiState.Loading

            when (
                val remote = mobileSync.verifyRegistration(
                    fullName = pending.fullName,
                    email = pending.email,
                    code = code,
                    password = pending.password,
                    directionName = pending.direction
                )
            ) {
                is RemoteResult.Success -> {
                    pendingRegistration = null
                    _codeRequested.value = false
                    _currentUser.value = remote.value
                    _registerState.value = UiState.Success(Unit)
                }

                is RemoteResult.Failure -> {
                    _codeRequested.value = true
                    _registerState.value = UiState.Error(remote.message)
                }

                is RemoteResult.Skipped -> {
                    _registerState.value = UiState.Error("Сервер регистрации недоступен")
                }
            }
        }
    }

    fun cancelRegistration() {
        pendingRegistration = null
        _codeRequested.value = false
        _debugCode.value = null
        _registerState.value = UiState.Idle
    }

    /**
     * Резервный путь: сервер недоступен, создаём учётную запись только в Room.
     * При первом же успешном входе/синхронизации серверная запись имеет приоритет.
     */
    private suspend fun registerLocally(
        fullName: String,
        direction: String,
        email: String,
        pass: String,
        role: String
    ) {
        pendingRegistration = null
        _codeRequested.value = false

        val newUser = UserEntity(
            fullName = fullName.trim(),
            direction = direction,
            email = email,
            password = pass,
            role = role
        )
        val newId = userDao.insertUser(newUser)
        val savedUser = newUser.copy(id = newId.toInt())
        sessionManager.saveSession(savedUser.id, savedUser.email, savedUser.fullName)
        _currentUser.value = savedUser
        _registerState.value = UiState.Success(Unit)
    }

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

    /** Подтягивает серверное состояние; вызывается при старте и возврате в приложение. */
    suspend fun refresh() {
        val result = mobileSync.refresh()
        if (result is RemoteResult.Success) {
            refreshDirectionTitles()
            restoreSession()?.let { _currentUser.value = it }
        }
    }

    suspend fun logout() {
        mobileSync.logout()
        sessionManager.clearSession()
        _currentUser.value = null
    }

    fun loadDisciplines() {
        viewModelScope.launch {
            // Не мигаем спиннером при возврате в приложение, если кэш уже показан.
            if (_disciplinesState.value !is UiState.Success) {
                _disciplinesState.value = UiState.Loading
            }

            // Сначала кэш (мгновенно), затем серверные изменения из веб-админки.
            emitDisciplines()
            mobileSync.refresh()
            emitDisciplines()
        }
    }

    private suspend fun emitDisciplines() {
        try {
            val subjectsFromDb = subjectDao.getAllSubjects()
            val userId = sessionManager.userId.first()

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
