package ru.ritg.assessmentvt.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.SubjectEntity
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserEntity
import javax.inject.Inject

@HiltViewModel
class AdminViewModel @Inject constructor(
    private val userDao: UserDao,
    private val subjectDao: SubjectDao
) : ViewModel() {

    private val _users = MutableStateFlow<List<UserEntity>>(emptyList())
    val users: StateFlow<List<UserEntity>> = _users

    private val _subjects = MutableStateFlow<List<SubjectEntity>>(emptyList())
    val subjects: StateFlow<List<SubjectEntity>> = _subjects

    fun loadUsers() {
        viewModelScope.launch {
            _users.value = userDao.getAllUsers()
        }
    }

    fun addUser(fullName: String, email: String, pass: String, role: String) {
        viewModelScope.launch {
            val newUser = UserEntity(fullName = fullName, email = email, password = pass, role = role)
            userDao.insertUser(newUser)
            loadUsers()
        }
    }

    fun deleteUser(id: Int) {
        viewModelScope.launch {
            userDao.deleteUser(id)
            loadUsers()
        }
    }

    fun loadSubjects() {
        viewModelScope.launch {
            _subjects.value = subjectDao.getAllSubjects()
        }
    }

    fun addSubject(title: String, description: String, deadline: String, timeLimit: Int, questionsCount: Int) {
        viewModelScope.launch {
            val newSubject = SubjectEntity(
                title = title,
                description = description,
                deadline = deadline,
                timeLimitMinutes = timeLimit,
                questionsCount = questionsCount
            )
            subjectDao.insertSubject(newSubject)
            loadSubjects()
        }
    }

    fun deleteSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            subjectDao.deleteSubject(subject)
            loadSubjects()
        }
    }
}