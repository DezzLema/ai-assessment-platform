package ru.ritg.assessmentvt.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.QuestionEntity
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

    // Состояние для вопросов текущего выбранного предмета
    private val _questions = MutableStateFlow<List<QuestionEntity>>(emptyList())
    val questions: StateFlow<List<QuestionEntity>> = _questions

    fun loadUsers() {
        viewModelScope.launch { _users.value = userDao.getAllUsers() }
    }

    fun addUser(fullName: String, email: String, pass: String, role: String, direction: String) {
        viewModelScope.launch {
            userDao.insertUser(
                UserEntity(
                    fullName = fullName,
                    email = email,
                    password = pass,
                    role = role,
                    direction = direction
                )
            )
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
        viewModelScope.launch { _subjects.value = subjectDao.getAllSubjects() }
    }

    fun addSubject(title: String, description: String, deadline: String, timeLimit: Int, questionsCount: Int) {
        viewModelScope.launch {
            subjectDao.insertSubject(SubjectEntity(title = title, description = description, deadline = deadline, timeLimitMinutes = timeLimit, questionsCount = questionsCount))
            loadSubjects()
        }
    }

    fun deleteSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            subjectDao.deleteQuestionsForSubject(subject.id)
            subjectDao.deleteSubject(subject)
            loadSubjects()
        }
    }

    // Загрузка вопросов для конкретного предмета
    fun loadQuestionsForSubject(subjectId: Int) {
        viewModelScope.launch {
            _questions.value = subjectDao.getQuestionsForSubject(subjectId)
        }
    }

    // Добавление нового вопроса
    fun addQuestion(subjectId: Int, text: String) {
        viewModelScope.launch {
            subjectDao.insertQuestion(QuestionEntity(subjectId = subjectId, text = text))
            loadQuestionsForSubject(subjectId)
        }
    }

    // Редактирование существующего вопроса
    fun updateQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            subjectDao.updateQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }
}