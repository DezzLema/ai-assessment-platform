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
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val userDao: UserDao,
    private val attemptDao: AttemptDao,
    private val sessionManager: SessionManager
) : ViewModel() {

    private val _state = MutableStateFlow<ProfileUiState>(ProfileUiState.Loading)
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    fun loadProfile() {
        viewModelScope.launch {
            _state.value = ProfileUiState.Loading
            try {
                val user = resolveCurrentUser()
                if (user == null) {
                    _state.value = ProfileUiState.Error(
                        "Не удалось загрузить профиль. Войдите в аккаунт заново."
                    )
                    return@launch
                }

                val stats = ProfileStats(
                    attempts = attemptDao.getAttemptsCount(user.id),
                    passedDisciplines = attemptDao.getPassedDisciplinesCount(user.id, Grading.PASS_SCORE),
                    averageScore = attemptDao.getAverageScore(user.id)?.roundToInt()
                )
                _state.value = ProfileUiState.Success(user, stats)
            } catch (e: Exception) {
                _state.value = ProfileUiState.Error(e.message ?: "Ошибка загрузки профиля")
            }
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
}
