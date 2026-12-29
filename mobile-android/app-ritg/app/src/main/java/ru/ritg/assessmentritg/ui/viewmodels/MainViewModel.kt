package ru.ritg.assessmentritg.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AssessmentCard
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.DirectionEntity
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Discipline
import ru.ritg.assessmentritg.data.model.SubjectFolder
import ru.ritg.assessmentritg.data.repository.AuthRepository
import ru.ritg.assessmentritg.data.repository.LoginOutcome
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RegisterOutcome
import ru.ritg.assessmentritg.data.repository.VerifyOutcome
import ru.ritg.assessmentritg.utils.ErrorText
import ru.ritg.assessmentritg.utils.formatDate
import javax.inject.Inject

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class SubjectTestsData(
    val subjectId: String,
    val title: String,
    val description: String,
    val tests: List<Discipline>
)

// Состояние главного экрана: вход, регистрация, предметы и тесты.
@HiltViewModel
class MainViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val subjectDao: SubjectDao,
    private val directionDao: DirectionDao,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _currentUser = MutableStateFlow<UserEntity?>(null)
    val currentUser: StateFlow<UserEntity?> = _currentUser

    private val _loginState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val loginState: StateFlow<UiState<Unit>> = _loginState

    private val _loginNeedsVerification = MutableStateFlow(false)
    val loginNeedsVerification: StateFlow<Boolean> = _loginNeedsVerification

    private val _registerState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val registerState: StateFlow<UiState<Unit>> = _registerState

    private val _verificationState = MutableStateFlow<UiState<Unit>>(UiState.Loading)
    val verificationState: StateFlow<UiState<Unit>> = _verificationState

    private val _directionsState = MutableStateFlow<UiState<List<DirectionEntity>>>(UiState.Loading)
    val directionsState: StateFlow<UiState<List<DirectionEntity>>> = _directionsState

    private val _subjectsState = MutableStateFlow<UiState<List<SubjectFolder>>>(UiState.Loading)
    val subjectsState: StateFlow<UiState<List<SubjectFolder>>> = _subjectsState

    private val _subjectTestsState = MutableStateFlow<UiState<SubjectTestsData>>(UiState.Loading)
    val subjectTestsState: StateFlow<UiState<SubjectTestsData>> = _subjectTestsState

    /** Почта, для которой сейчас подтверждается код. */
    private val _pendingEmail = MutableStateFlow("")
    val pendingEmail: StateFlow<String> = _pendingEmail.asStateFlow()

    /**
     * Демонстрационный код: почтовый сервер не подключён, поэтому код показывается
     * в интерфейсе. В рабочем контуре его присылает письмо, а это поле остаётся пустым.
     */
    private val _demoCode = MutableStateFlow<String?>(null)
    val demoCode: StateFlow<String?> = _demoCode.asStateFlow()

    // Вход по почте и паролю.
    fun login(email: String, pass: String) {
        viewModelScope.launch {
            _loginState.value = UiState.Loading
            _loginNeedsVerification.value = false
            when (val outcome = authRepository.login(email, pass)) {
                is LoginOutcome.Success -> {
                    _currentUser.value = outcome.user
                    _loginState.value = UiState.Success(Unit)
                }

                is LoginOutcome.Failure -> {
                    if (outcome.needsEmailVerification) {
                        _loginNeedsVerification.value = true
                        _pendingEmail.value = email.trim().lowercase()
                        _demoCode.value = outcome.demoCode
                    }
                    _loginState.value = UiState.Error(outcome.message)
                }
            }
        }
    }

    // Регистрация и запрос кода на почту.
    fun register(
        fullName: String,
        directionId: String?,
        email: String,
        pass: String,
        consentToPersonalData: Boolean
    ) {
        viewModelScope.launch {
            _registerState.value = UiState.Loading
            when (val outcome = authRepository.register(fullName, directionId, email, pass, consentToPersonalData)) {
                is RegisterOutcome.CodeSent -> {
                    _pendingEmail.value = outcome.email
                    _demoCode.value = outcome.demoCode
                    _registerState.value = UiState.Success(Unit)
                }

                is RegisterOutcome.Failure -> _registerState.value = UiState.Error(outcome.message)
            }
        }
    }

    // Повторно отправляет код подтверждения.
    fun resendCode() {
        val email = _pendingEmail.value
        if (email.isBlank()) return
        viewModelScope.launch {
            _verificationState.value = UiState.Loading
            when (val outcome = authRepository.resendCode(email)) {
                is RegisterOutcome.CodeSent -> {
                    _demoCode.value = outcome.demoCode
                    _verificationState.value = UiState.Success(Unit)
                }

                is RegisterOutcome.Failure -> _verificationState.value = UiState.Error(outcome.message)
            }
        }
    }

    // Подтверждает почту кодом.
    fun verifyEmail(code: String) {
        viewModelScope.launch {
            _verificationState.value = UiState.Loading
            when (val outcome = authRepository.verifyEmail(_pendingEmail.value, code)) {
                VerifyOutcome.Success -> {
                    _demoCode.value = null
                    _verificationState.value = UiState.Success(Unit)
                }

                is VerifyOutcome.Failure -> _verificationState.value = UiState.Error(outcome.message)
            }
        }
    }

    // Сбрасывает состояние подтверждения.
    fun clearVerificationState() {
        _verificationState.value = UiState.Loading
    }

    // Загружает направления для регистрации.
    fun loadDirections() {
        viewModelScope.launch {
            _directionsState.value = try {
                UiState.Success(directionDao.listActive())
            } catch (e: Exception) {
                UiState.Error(ErrorText.forUser(e, "Не удалось загрузить направления"))
            }
        }
    }

    // Восстанавливает сессию при старте.
    suspend fun restoreSession(): UserEntity? {
        val user = authRepository.currentUser()
        _currentUser.value = user
        if (user == null) {
            sessionManager.clearSession()
        }
        return user
    }

    /** Тихо подтягивает серверные изменения и досылает попытки. */
    fun syncFromServer() {
        viewModelScope.launch {
            mobileSync.refresh()
            loadSubjects()
        }
    }

    // Обновление на переднем плане и по таймеру: изменения с сервера приходят без перезапуска.
    // Пока пользователь не вошёл, запросов нет.
    fun syncIfSignedIn() {
        if (_currentUser.value == null) return
        syncFromServer()
    }

    // Выходит и очищает сессию.
    suspend fun logout() {
        authRepository.logout()
        _currentUser.value = null
    }

    // Загружает предметы студента.
    fun loadSubjects() {
        viewModelScope.launch {
            _subjectsState.value = UiState.Loading
            try {
                val cards = subjectDao.studentSubjectCards()
                _subjectsState.value = UiState.Success(
                    cards.map { card ->
                        SubjectFolder(
                            id = card.subjectId,
                            title = card.title,
                            description = card.description.orEmpty(),
                            testsCount = card.testsCount
                        )
                    }
                )
            } catch (e: Exception) {
                _subjectsState.value = UiState.Error(ErrorText.forUser(e, "Ошибка загрузки предметов"))
            }
        }
    }

    // Загружает тесты предмета.
    fun loadSubjectTests(subjectId: String) {
        viewModelScope.launch {
            _subjectTestsState.value = UiState.Loading
            try {
                val subject = subjectDao.subjectById(subjectId)
                val userId = sessionManager.userId.first()
                val tests = subjectDao.testsForSubject(subjectId, userId).map { it.toDiscipline() }
                _subjectTestsState.value = UiState.Success(
                    SubjectTestsData(
                        subjectId = subjectId,
                        title = subject?.title ?: "Предмет",
                        description = subject?.description.orEmpty(),
                        tests = tests
                    )
                )
            } catch (e: Exception) {
                _subjectTestsState.value = UiState.Error(ErrorText.forUser(e, "Ошибка загрузки тестов"))
            }
        }
    }

    // Преобразует карточку из БД в модель экрана.
    private fun AssessmentCard.toDiscipline(): Discipline = Discipline(
        id = assessmentId,
        title = title,
        description = description.orEmpty(),
        deadline = availableUntil?.let(::formatDate).orEmpty(),
        timeLimitMinutes = durationMinutes,
        questionsCount = questionsCount,
        bestScore = bestPercent,
        status = status.wire,
        materials = emptyList(),
        availableUntil = availableUntil
    )
}
