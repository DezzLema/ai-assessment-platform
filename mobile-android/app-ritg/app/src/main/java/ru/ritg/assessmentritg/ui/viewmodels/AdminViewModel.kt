package ru.ritg.assessmentritg.ui.viewmodels

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.ai.AiModelRegistry
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.MaterialDao
import ru.ritg.assessmentritg.data.local.MaterialEntity
import ru.ritg.assessmentritg.data.local.MaterialStorage
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.GenerationJob
import ru.ritg.assessmentritg.data.model.GenerationPolling
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

data class MaterialsUiState(
    val subjectId: Int? = null,
    val isLoading: Boolean = false,
    val isUploading: Boolean = false,
    val materials: List<MaterialEntity> = emptyList(),
    val error: String? = null
)

/**
 * Админ-панель работает по схеме «сначала сервер, потом Room»: изменения уходят в Laravel
 * и только после успешного ответа применяются локально. Ошибка сервера/сети показывается
 * в UI через [operationError], локальное состояние при этом не меняется.
 */
@HiltViewModel
class AdminViewModel @Inject constructor(
    private val userDao: UserDao,
    private val subjectDao: SubjectDao,
    private val materialDao: MaterialDao,
    private val directionDao: DirectionDao,
    private val materialStorage: MaterialStorage,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _users = MutableStateFlow<List<UserEntity>>(emptyList())
    val users: StateFlow<List<UserEntity>> = _users

    /**
     * Роль текущего пользователя: преподавателю недоступны создание/удаление
     * пользователей и аттестаций. Сервер проверяет права сам, UI лишь не предлагает
     * запрещённые действия.
     */
    private val _currentRole = MutableStateFlow<String?>(null)
    val currentRole: StateFlow<String?> = _currentRole.asStateFlow()

    init {
        viewModelScope.launch { _currentRole.value = resolveCurrentRole() }
        // Генерация могла идти, пока приложение было закрыто: вспоминаем сохранённые задания.
        restoreGenerationJobs()
    }

    private suspend fun resolveCurrentRole(): String? {
        val id = sessionManager.userId.first()
        val email = sessionManager.userEmail.first()
        val user = when {
            id > 0 -> userDao.getUserById(id)
            email.isNotBlank() -> userDao.getUserByEmail(email)
            else -> null
        }
        return user?.role
    }

    /**
     * Направления из серверного справочника: именно их названия принимает API.
     * Локальный список `Directions.list` — только офлайн-заглушка для UI.
     */
    private val _directionTitles = MutableStateFlow<List<String>>(emptyList())
    val directionTitles: StateFlow<List<String>> = _directionTitles

    init {
        viewModelScope.launch { refreshDirectionTitles() }
    }

    private suspend fun refreshDirectionTitles() {
        _directionTitles.value = directionDao.getAll().map { it.title }.filter { it.isNotBlank() }
    }

    private val _subjects = MutableStateFlow<List<SubjectEntity>>(emptyList())
    val subjects: StateFlow<List<SubjectEntity>> = _subjects

    private val _questions = MutableStateFlow<List<QuestionEntity>>(emptyList())
    val questions: StateFlow<List<QuestionEntity>> = _questions

    private val _materialsState = MutableStateFlow(MaterialsUiState())
    val materialsState: StateFlow<MaterialsUiState> = _materialsState.asStateFlow()

    /**
     * Фоновая генерация по аттестациям: `subjectId -> задание`.
     *
     * Опрос статуса живёт в [viewModelScope], а не в диалоге, поэтому закрытие диалога
     * или уход в фон не останавливают прогресс. Задание сохраняется в SharedPreferences,
     * поэтому после перезапуска процесса опрос восстанавливается с того же `jobId`.
     */
    private val _generationStates = MutableStateFlow<Map<Int, GenerationJob>>(emptyMap())
    val generationStates: StateFlow<Map<Int, GenerationJob>> = _generationStates.asStateFlow()

    /** Активные циклы опроса по аттестациям: второй цикл на предмет не запускается. */
    private val generationPollers = mutableMapOf<Int, Job>()

    /** Последняя ошибка сервера для показа в админ-панели. */
    private val _operationError = MutableStateFlow<String?>(null)
    val operationError: StateFlow<String?> = _operationError.asStateFlow()

    /**
     * Итог завершённой генерации («Готово: добавлено …»). Отдельный канал, потому что
     * это не ошибка: показываем нейтральной плашкой на любой вкладке.
     */
    private val _generationMessage = MutableStateFlow<String?>(null)
    val generationMessage: StateFlow<String?> = _generationMessage.asStateFlow()

    fun dismissGenerationMessage() {
        _generationMessage.value = null
    }

    val generationModelTitle: StateFlow<String> = aiSettingsRepository.generationModelId
        .map { modelId -> aiModelRegistry.generationModelTitle(modelId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = aiModelRegistry.generationModelTitle(aiModelRegistry.defaultGenerationModelId)
        )

    fun dismissError() {
        _operationError.value = null
    }

    fun loadUsers() {
        viewModelScope.launch {
            _users.value = userDao.getAllUsers()
            // Список сотрудников видят только админ/методист — сервер решит это сам.
            mobileSync.refresh()
            _users.value = userDao.getAllUsers()
            refreshDirectionTitles()
        }
    }

    fun addUser(fullName: String, email: String, pass: String, role: String, direction: String) {
        viewModelScope.launch {
            val name = fullName.trim()
            val normalizedEmail = email.trim().lowercase()

            if (name.length < 3) {
                _operationError.value = "Укажите ФИО полностью"
                return@launch
            }
            if (!EMAIL_PATTERN.matches(normalizedEmail)) {
                _operationError.value = "Проверьте адрес почты"
                return@launch
            }
            if (pass.length < MIN_PASSWORD_LENGTH) {
                _operationError.value = "Пароль должен быть не короче $MIN_PASSWORD_LENGTH символов"
                return@launch
            }
            val existing = userDao.getUserByEmail(normalizedEmail)
            if (existing != null) {
                _operationError.value = "Пользователь с такой почтой уже существует"
                return@launch
            }

            val user = UserEntity(
                fullName = name,
                email = normalizedEmail,
                password = pass,
                role = role,
                direction = direction
            )

            when (val remote = mobileSync.createUser(user, pass)) {
                is RemoteResult.Success -> {
                    userDao.insertUser(user.copy(externalId = remote.value))
                    loadUsers()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message

                is RemoteResult.Skipped -> {
                    // Серверная сессия отсутствует (офлайн-режим) — как в app-vt,
                    // сохраняем локально, иначе админ потеряет введённые данные.
                    userDao.insertUser(user)
                    loadUsers()
                }
            }
        }
    }

    fun deleteUser(id: Int) {
        viewModelScope.launch {
            val user = userDao.getUserById(id) ?: return@launch

            if (user.externalId.isBlank()) {
                userDao.deleteUser(id)
                loadUsers()
                return@launch
            }

            when (val remote = mobileSync.deleteUser(user)) {
                is RemoteResult.Success, is RemoteResult.Skipped -> {
                    userDao.deleteUser(id)
                    loadUsers()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message
            }
        }
    }

    fun loadSubjects() {
        viewModelScope.launch {
            _subjects.value = subjectDao.getAllSubjects()
            mobileSync.refresh()
            _subjects.value = subjectDao.getAllSubjects()
        }
    }

    fun addSubject(
        title: String,
        description: String,
        deadline: String,
        timeLimit: Int,
        questionsCount: Int
    ) {
        viewModelScope.launch {
            if (title.isBlank()) {
                _operationError.value = "Укажите название аттестации"
                return@launch
            }

            val subject = SubjectEntity(
                title = title.trim(),
                description = description.trim(),
                deadline = deadline.trim(),
                timeLimitMinutes = timeLimit,
                questionsCount = questionsCount
            )

            when (val remote = mobileSync.createSubject(subject)) {
                is RemoteResult.Success -> {
                    subjectDao.insertSubject(subject.copy(externalId = remote.value))
                    loadSubjects()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message

                is RemoteResult.Skipped -> {
                    subjectDao.insertSubject(subject)
                    loadSubjects()
                }
            }
        }
    }

    fun updateSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            if (subject.externalId.isBlank()) {
                subjectDao.updateSubject(subject)
                loadSubjects()
                return@launch
            }

            when (val remote = mobileSync.updateSubject(subject)) {
                is RemoteResult.Success, is RemoteResult.Skipped -> {
                    subjectDao.updateSubject(subject)
                    loadSubjects()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message
            }
        }
    }

    fun deleteSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            if (subject.externalId.isNotBlank()) {
                when (val remote = mobileSync.deleteSubject(subject)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _operationError.value = remote.message
                        return@launch
                    }
                }
            }

            subjectDao.deleteQuestionsForSubject(subject.id)
            materialDao.deleteForSubject(subject.id)
            materialStorage.deleteAll(subject.id)
            subjectDao.deleteSubject(subject)
            if (_materialsState.value.subjectId == subject.id) {
                _materialsState.value = MaterialsUiState()
            }
            loadSubjects()
        }
    }

    fun loadQuestionsForSubject(subjectId: Int) {
        viewModelScope.launch {
            _questions.value = subjectDao.getQuestionsForSubject(subjectId)

            val subject = subjectDao.getSubjectById(subjectId) ?: return@launch
            if (subject.externalId.isNotBlank()) {
                mobileSync.pullSubjectQuestions(subject)
                _questions.value = subjectDao.getQuestionsForSubject(subjectId)
            }
        }
    }

    fun addQuestion(subjectId: Int, text: String) {
        viewModelScope.launch {
            if (text.isBlank()) return@launch
            val subject = subjectDao.getSubjectById(subjectId) ?: return@launch

            if (subject.externalId.isBlank()) {
                _operationError.value =
                    "Аттестация не сохранена на сервере — вопрос нельзя сохранить"
                return@launch
            }

            val question = QuestionEntity(subjectId = subjectId, text = text.trim())

            when (val remote = mobileSync.createQuestion(subject, question)) {
                is RemoteResult.Success -> {
                    subjectDao.insertQuestion(question.copy(externalId = remote.value))
                    loadQuestionsForSubject(subjectId)
                }

                is RemoteResult.Failure -> _operationError.value = remote.message

                is RemoteResult.Skipped -> {
                    subjectDao.insertQuestion(question)
                    loadQuestionsForSubject(subjectId)
                }
            }
        }
    }

    fun updateQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            val subject = subjectDao.getSubjectById(question.subjectId)
            if (subject != null && subject.externalId.isNotBlank() &&
                question.externalId.isNotBlank()
            ) {
                when (val remote = mobileSync.updateQuestion(subject, question)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _operationError.value = remote.message
                        return@launch
                    }
                }
            }

            subjectDao.updateQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun deleteQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            val subject = subjectDao.getSubjectById(question.subjectId)
            if (subject != null && subject.externalId.isNotBlank() &&
                question.externalId.isNotBlank()
            ) {
                when (val remote = mobileSync.deleteQuestion(subject, question)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _operationError.value = remote.message
                        return@launch
                    }
                }
            }

            subjectDao.deleteQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }

    // --- Фоновая генерация вопросов ---

    /**
     * Запускает генерацию на сервере (`POST .../questions/generate`, HTTP 202).
     *
     * Запрос больше не ждёт модель: сервер сразу возвращает `jobId`, а прогресс
     * приходит отдельными опросами. Пока задание активно, повторный запуск по той же
     * аттестации игнорируется, чтобы не создавать дубли.
     */
    fun generateQuestions(subjectId: Int, count: Int) {
        viewModelScope.launch {
            if (_generationStates.value[subjectId]?.isActive == true) return@launch

            val subject = subjectDao.getSubjectById(subjectId)
            if (subject == null) {
                _operationError.value = "Аттестация не найдена"
                return@launch
            }
            if (subject.externalId.isBlank()) {
                _operationError.value =
                    "Аттестация не сохранена на сервере — вопросы некуда сохранить"
                return@launch
            }
            if (count <= 0) {
                _operationError.value = "Укажите, сколько вопросов создать"
                return@launch
            }

            _generationMessage.value = null

            // Оптимистичное состояние: прогресс-бар появляется сразу после нажатия.
            publishGeneration(
                subjectId,
                GenerationJob(
                    jobId = "",
                    status = GenerationJob.STATUS_QUEUED,
                    requested = count,
                    created = 0
                )
            )

            when (val remote = mobileSync.startQuestionGeneration(subject, count)) {
                is RemoteResult.Success -> {
                    publishGeneration(subjectId, remote.value)
                    startGenerationPolling(subjectId, remote.value, immediate = false)
                }

                is RemoteResult.Failure -> {
                    clearGeneration(subjectId)
                    _operationError.value = remote.message
                }

                // Нет токена: задание не создать. Это не ожидание модели, а отсутствие входа.
                is RemoteResult.Skipped -> {
                    clearGeneration(subjectId)
                    _operationError.value = "Требуется вход в систему"
                }
            }
        }
    }

    /**
     * Возобновляет опрос сохранённого задания: вызывается при открытии вкладки
     * «Вопросы», выборе аттестации и возвращении приложения на экран.
     */
    fun resumeGeneration(subjectId: Int) {
        val jobId = mobileSync.storedGenerationJob(subjectId) ?: return
        val current = _generationStates.value[subjectId]
        if (current?.jobId == jobId && current.isActive &&
            generationPollers[subjectId]?.isActive == true
        ) {
            return
        }
        val restored = GenerationJob.restored(jobId)
        publishGeneration(subjectId, restored)
        startGenerationPolling(subjectId, restored, immediate = true)
    }

    /** Восстанавливает опрос всех сохранённых заданий (после перезапуска процесса). */
    fun restoreGenerationJobs() {
        if (!mobileSync.hasSession()) return
        mobileSync.storedGenerationSubjects().forEach { subjectId ->
            resumeGeneration(subjectId)
        }
    }

    /** Скрывает из UI завершённое или упавшее задание (кнопка «Скрыть» у баннера). */
    fun dismissGeneration(subjectId: Int) {
        val job = _generationStates.value[subjectId] ?: return
        // Активное задание не сбрасываем: генерация на сервере ещё идёт.
        if (job.isActive) return
        generationPollers.remove(subjectId)?.cancel()
        clearGeneration(subjectId)
    }

    /**
     * Цикл опроса статуса в [viewModelScope] с шагом `2 с`.
     *
     * Генерация выполняется на сервере, поэтому обрыв связи или ошибка одного запроса
     * не считаются провалом: опрос продолжается, а пока запросы не проходят, диалог
     * и баннер показывают спокойную подпись «Связь нестабильна…». Останавливаемся
     * только когда сервер вернул `done`/`failed` (или если сервер молчит 10 минут /
     * задание ждём дольше 30 минут — предела самой очереди на сервере).
     *
     * На `done` (в том числе частичном: `created < requested` + пояснение в `error`)
     * перечитываем банк вопросов и снимаем задание с хранения; на `failed` показываем
     * серверный текст ошибки. Если время ожидания вышло, `jobId` остаётся в хранилище,
     * и опрос возобновится при возврате на вкладку.
     */
    private fun startGenerationPolling(
        subjectId: Int,
        initial: GenerationJob,
        immediate: Boolean
    ) {
        generationPollers.remove(subjectId)?.cancel()
        generationPollers[subjectId] = viewModelScope.launch {
            var job = initial
            var polls = 0
            var unstable = false
            var delayBeforePoll = !immediate
            val startedAt = System.nanoTime()
            var lastReplyAt = startedAt

            while (
                GenerationPolling.shouldContinue(
                    job = job,
                    elapsedMs = (System.nanoTime() - startedAt) / 1_000_000,
                    silenceMs = (System.nanoTime() - lastReplyAt) / 1_000_000,
                    polls = polls
                )
            ) {
                if (delayBeforePoll) delay(GenerationPolling.INTERVAL_MS)
                delayBeforePoll = true
                polls++

                val next = (mobileSync.questionGenerationStatus(job.jobId) as? RemoteResult.Success)?.value
                if (next == null) {
                    // Сеть/сервер моргнули: генерация на сервере не прерывается,
                    // поэтому просто продолжаем опрос и показываем мягкий статус.
                    if (!unstable) {
                        unstable = true
                        publishGeneration(subjectId, job.copy(connectionUnstable = true))
                    }
                    continue
                }
                unstable = false
                lastReplyAt = System.nanoTime()
                job = next
                publishGeneration(subjectId, job)
            }

            // Последнее известное состояние задания; связь могла прерваться уже после
            // того, как сервер закончил, поэтому результат фиксируем по последнему ответу.
            val settled = job.copy(connectionUnstable = false)
            when {
                settled.isFailed -> {
                    mobileSync.forgetGenerationJob(subjectId)
                    publishGeneration(subjectId, settled)
                    _operationError.value = settled.error ?: "Не удалось сгенерировать вопросы"
                }

                settled.isDone -> {
                    mobileSync.forgetGenerationJob(subjectId)
                    publishGeneration(subjectId, settled)

                    // Вопросы уже в банке на сервере: перечитываем список (loadQuestionsForSubject
                    // сам забирает серверный банк и обновляет Room).
                    loadQuestionsForSubject(subjectId)
                    _generationMessage.value = settled.doneMessage()
                }

                // Время ожидания вышло: задание остаётся в хранилище,
                // опрос возобновится при возврате на вкладку.
                else -> Unit
            }

            val self = coroutineContext[Job]
            if (generationPollers[subjectId] === self) generationPollers.remove(subjectId)
        }
    }

    private fun publishGeneration(subjectId: Int, job: GenerationJob) {
        _generationStates.update { states -> states + (subjectId to job) }
    }

    private fun clearGeneration(subjectId: Int) {
        _generationStates.update { states -> states - subjectId }
    }

    fun openMaterials(subjectId: Int) {
        _materialsState.value = MaterialsUiState(subjectId = subjectId, isLoading = true)
        viewModelScope.launch {
            try {
                val cached = materialDao.getForSubject(subjectId)
                _materialsState.update { it.copy(isLoading = false, materials = cached) }

                // Материалы, загруженные через веб-админку или другим клиентом.
                val subject = subjectDao.getSubjectById(subjectId)
                if (subject != null && subject.externalId.isNotBlank()) {
                    when (val remote = mobileSync.pullSubjectMaterials(subject)) {
                        is RemoteResult.Failure ->
                            _materialsState.update { it.copy(error = remote.message) }

                        else -> Unit
                    }
                    _materialsState.update {
                        it.copy(materials = materialDao.getForSubject(subjectId))
                    }
                }
            } catch (e: Exception) {
                _materialsState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "Ошибка загрузки материалов"
                    )
                }
            }
        }
    }

    /** Скачивает материал с сервера и отдаёт файл в UI для открытия. */
    fun downloadMaterial(material: MaterialEntity, onReady: (MaterialEntity) -> Unit) {
        viewModelScope.launch {
            _materialsState.update { it.copy(error = null) }
            when (val remote = mobileSync.downloadMaterial(material)) {
                is RemoteResult.Success -> {
                    val updated = materialDao.getByExternalId(material.externalId) ?: material
                    onReady(updated)
                }

                is RemoteResult.Failure ->
                    _materialsState.update { it.copy(error = remote.message) }

                is RemoteResult.Skipped ->
                    _materialsState.update { it.copy(error = "Нет связи с сервером") }
            }
        }
    }

    fun closeMaterials() {
        _materialsState.value = MaterialsUiState()
    }

    fun addMaterial(uri: Uri) {
        val subjectId = _materialsState.value.subjectId ?: return
        viewModelScope.launch {
            _materialsState.update { it.copy(isUploading = true, error = null) }

            val saved = materialStorage.save(subjectId, uri).getOrElse { error ->
                _materialsState.update {
                    it.copy(
                        isUploading = false,
                        error = error.message ?: "Не удалось прикрепить файл"
                    )
                }
                return@launch
            }

            when (val remote = mobileSync.uploadMaterial(saved)) {
                is RemoteResult.Success -> {
                    materialDao.insert(saved.copy(externalId = remote.value))
                }

                is RemoteResult.Failure -> {
                    // Файл уже сохранён локально как черновик: показываем ошибку,
                    // но не выдаём загруженный материал за серверный.
                    materialDao.insert(saved)
                    _materialsState.update { it.copy(error = remote.message) }
                }

                is RemoteResult.Skipped -> {
                    materialDao.insert(saved)
                }
            }

            _materialsState.update {
                it.copy(
                    isUploading = false,
                    materials = materialDao.getForSubject(subjectId)
                )
            }
        }
    }

    fun deleteMaterial(material: MaterialEntity) {
        viewModelScope.launch {
            if (material.externalId.isNotBlank()) {
                when (val remote = mobileSync.deleteMaterial(material)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _materialsState.update { it.copy(error = remote.message) }
                        return@launch
                    }
                }
            }

            try {
                materialStorage.delete(material)
                materialDao.delete(material)
                val subjectId = _materialsState.value.subjectId ?: material.subjectId
                _materialsState.update {
                    it.copy(materials = materialDao.getForSubject(subjectId))
                }
            } catch (e: Exception) {
                _materialsState.update {
                    it.copy(error = e.message ?: "Не удалось удалить файл")
                }
            }
        }
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 8
        val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }
}
