package ru.ritg.assessmentritg.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.data.repository.AuthRepository
import ru.ritg.assessmentritg.utils.ErrorText
import javax.inject.Inject
import kotlin.math.roundToInt

data class ProfileStats(
    val attempts: Int,
    val passedDisciplines: Int,
    val averageScore: Int?
)

sealed interface ProfileUiState {
    data object Loading : ProfileUiState
    data class Success(
        val user: UserEntity,
        val directionTitle: String?,
        val stats: ProfileStats
    ) : ProfileUiState

    data class Error(val message: String) : ProfileUiState

    /** Аккаунт удалён по запросу пользователя. */
    data object Deleted : ProfileUiState
}

// Профиль пользователя: данные, статистика и удаление аккаунта.
@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val userDao: UserDao,
    private val attemptDao: AttemptDao
) : ViewModel() {

    private val _state = MutableStateFlow<ProfileUiState>(ProfileUiState.Loading)
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    // Загружает профиль и статистику.
    fun loadProfile() {
        viewModelScope.launch {
            _state.value = ProfileUiState.Loading
            try {
                val user = authRepository.currentUser()
                if (user == null) {
                    _state.value = ProfileUiState.Error(
                        "Не удалось загрузить профиль. Войдите в аккаунт заново."
                    )
                    return@launch
                }

                val stats = ProfileStats(
                    attempts = attemptDao.countFinishedAttempts(user.id),
                    passedDisciplines = attemptDao.countPassedAssessments(user.id, Grading.PASS_SCORE),
                    averageScore = attemptDao.averagePercent(user.id)?.roundToInt()
                )
                val directionTitle = userDao.rowById(user.id)?.directionTitle
                _state.value = ProfileUiState.Success(user, directionTitle, stats)
            } catch (e: Exception) {
                _state.value = ProfileUiState.Error(ErrorText.forUser(e, "Ошибка загрузки профиля"))
            }
        }
    }

    // Удаляет аккаунт и отдаёт управление навигации.
    fun deleteAccount(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val user = authRepository.currentUser() ?: return@launch
            val result = authRepository.requestAccountDeletion(user.id, reason = null)
            result.fold(
                onSuccess = {
                    _state.value = ProfileUiState.Deleted
                    onDeleted()
                },
                onFailure = { error ->
                    // Сервер не подтвердил удаление — аккаунт остаётся, показываем причину.
                    _state.value = ProfileUiState.Error(
                        ErrorText.forUser(error, "Не удалось удалить аккаунт. Попробуйте позже.")
                    )
                }
            )
        }
    }
}
