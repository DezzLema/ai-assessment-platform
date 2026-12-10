package ru.ritg.assessmentritg.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject
import kotlin.math.roundToInt

data class ProfileStats(
    val attempts: Int,
    val passedDisciplines: Int,
    val averageScore: Int?
)

sealed interface ProfileUiState {
    data object Loading : ProfileUiState
    data class Success(val user: UserEntity, val stats: ProfileStats) : ProfileUiState
    data class Error(val message: String) : ProfileUiState

    /** Аккаунт удалён по запросу сотрудника. */
    data object Deleted : ProfileUiState
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val userDao: UserDao,
    private val attemptDao: AttemptDao,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _state = MutableStateFlow<ProfileUiState>(ProfileUiState.Loading)
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    fun loadProfile() {
        viewModelScope.launch {
            _state.value = ProfileUiState.Loading

            // 1. Кэш: профиль показывается сразу.
            if (emitProfile(initial = true)) return@launch

            // 2. Сервер: ФИО/направление могли изменить в веб-админке.
            mobileSync.refresh()
            emitProfile(initial = false)
        }
    }

    /**
     * Публикует состояние из Room. Возвращает true, если профиль не найден
     * (дальше нет смысла идти на сервер).
     */
    private suspend fun emitProfile(initial: Boolean): Boolean {
        return try {
            val user = resolveCurrentUser()
            if (user == null) {
                _state.value = ProfileUiState.Error(
                    "Не удалось загрузить профиль. Войдите в аккаунт заново."
                )
                return true
            }

            val stats = ProfileStats(
                attempts = attemptDao.getAttemptsCount(user.id),
                passedDisciplines = attemptDao.getPassedDisciplinesCount(
                    user.id,
                    Grading.PASS_SCORE
                ),
                averageScore = attemptDao.getAverageScore(user.id)?.roundToInt()
            )

            _state.value = ProfileUiState.Success(user, stats)
            false
        } catch (e: Exception) {
            if (initial) {
                _state.value = ProfileUiState.Error(e.message ?: "Ошибка загрузки профиля")
            }
            true
        }
    }

    private suspend fun resolveCurrentUser(): UserEntity? {
        val savedId = sessionManager.userId.first()
        val savedEmail = sessionManager.userEmail.first()
        return when {
            savedId > 0 -> userDao.getUserById(savedId)
            savedEmail.isNotBlank() -> userDao.getUserByEmail(savedEmail)
            else -> null
        }
    }

    /**
     * Удаление аккаунта: сначала сервер (он скрывает учётную запись и запускает удаление
     * данных), затем локальная очистка сессии и кэша. Если сервер отказал или недоступен,
     * показываем ошибку и оставляем аккаунт — данные не должны разъезжаться с веб-версией.
     */
    fun deleteAccount(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _state.value = ProfileUiState.Loading
            when (val remote = mobileSync.deleteAccount()) {
                is RemoteResult.Success -> {
                    mobileSync.logout()
                    sessionManager.clearSession()
                    _state.value = ProfileUiState.Deleted
                    onDeleted()
                }

                is RemoteResult.Failure -> _state.value = ProfileUiState.Error(remote.message)

                is RemoteResult.Skipped -> _state.value = ProfileUiState.Error(
                    "Нет связи с сервером. Аккаунт не удалён — повторите позже."
                )
            }
        }
    }
}
