package ru.ritg.assessmentritg.ui.admin

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ru.ritg.assessmentritg.data.local.AssessmentEntity
import ru.ritg.assessmentritg.data.local.DirectionEntity
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SubjectCard
import ru.ritg.assessmentritg.data.local.UserRole
import ru.ritg.assessmentritg.data.local.UserRow
import ru.ritg.assessmentritg.ui.admin.results.AdminResultsTab
import ru.ritg.assessmentritg.ui.viewmodels.AdminViewModel
import ru.ritg.assessmentritg.utils.deadlineInput

// Панель администратора: пользователи, предметы, вопросы и ИИ.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    onLogout: () -> Unit,
    viewModel: AdminViewModel = hiltViewModel()
) {
    var selectedTab by remember { mutableStateOf(0) }
    val currentRole by viewModel.currentRole.collectAsState()
    val isAdmin = currentRole == null || currentRole == UserRole.ADMIN
    // Преподавателю недоступны «Пользователи» и создание/удаление предметов:
    // сервер такие действия отклонит, поэтому UI их не предлагает.
    val tabs = remember(isAdmin) {
        if (isAdmin) {
            listOf("Пользователи", "Предметы", "Вопросы", "Результаты", "ИИ")
        } else {
            // Раздел ИИ — только для администратора.
            listOf("Предметы", "Вопросы", "Результаты")
        }
    }

    val users by viewModel.users.collectAsState()
    val subjects by viewModel.subjects.collectAsState()
    val directions by viewModel.directions.collectAsState()
    val message by viewModel.message.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refreshFromServer()
    }

    // Веб-админка и другие клиенты пишут в ту же БД: по возвращении на экран
    // подтягиваем актуальные данные, чтобы списки не расходились.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshFromServer()
                // Генерация на сервере продолжается и в фоне: возобновляем опрос задания,
                // если процесс успел пересоздать ViewModel.
                viewModel.restoreGenerationJobs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Панель управления", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onLogout) {
                        Icon(
                            Icons.Default.ExitToApp,
                            contentDescription = "Выйти",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { paddingValues ->
        Column(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 0.dp
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) }
                    )
                }
            }

            message?.let { text ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = text,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::clearMessage) { Text("ОК") }
                    }
                }
            }

            // Вкладки у администратора и преподавателя разные по составу,
            // поэтому содержимое выбираем по названию вкладки, а не по индексу.
            when (tabs.getOrNull(selectedTab)) {
                "Пользователи" -> UsersTab(users, directions, viewModel, canManageUsers = true)
                "Предметы" -> SubjectsTab(
                    subjects = subjects,
                    viewModel = viewModel,
                    canCreateOrDelete = isAdmin
                )
                "Вопросы" -> QuestionsTab(subjects, viewModel)
                "Результаты" -> AdminResultsTab()
                "ИИ" -> if (isAdmin) AiSettingsTab()
            }
        }
    }
}

// Вкладка пользователей.
@Composable
fun UsersTab(
    users: List<UserRow>,
    directions: List<DirectionEntity>,
    viewModel: AdminViewModel,
    canManageUsers: Boolean = true
) {
    var showAddForm by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (canManageUsers) {
            Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (showAddForm) "Скрыть форму" else "Добавить пользователя")
            }
            if (showAddForm) {
                AddUserForm(directions = directions, onAdd = { name, email, pass, role, directionId ->
                    viewModel.addUser(name, email, pass, role, directionId)
                    showAddForm = false
                })
            }
        } else {
            Text(
                text = "Список сотрудников. Создание и удаление учётных записей доступно " +
                    "только администратору.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(users, key = { it.id }) { user ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(user.fullName, fontWeight = FontWeight.Bold)
                            Text("${user.email} • ${user.role.label}", fontSize = 12.sp)
                            if (!user.directionTitle.isNullOrBlank()) {
                                Text(user.directionTitle, fontSize = 12.sp)
                            }
                        }
                        if (canManageUsers) {
                            IconButton(onClick = { viewModel.deleteUser(user.id) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Удалить",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// Форма создания пользователя.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddUserForm(
    directions: List<DirectionEntity>,
    onAdd: (String, String, String, UserRole, String?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(UserRole.STUDENT) }
    var directionId by remember { mutableStateOf(directions.firstOrNull()?.id) }
    var directionExpanded by remember { mutableStateOf(false) }
    val selectedDirection = directions.firstOrNull { it.id == directionId }

    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("ФИО") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text("Пароль (не короче 8 символов)") },
                modifier = Modifier.fillMaxWidth()
            )
            ExposedDropdownMenuBox(
                expanded = directionExpanded,
                onExpandedChange = { directionExpanded = it },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = selectedDirection?.title ?: "Не выбрано",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Направление") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = directionExpanded)
                    },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = directionExpanded,
                    onDismissRequest = { directionExpanded = false }
                ) {
                    directions.forEach { direction ->
                        DropdownMenuItem(
                            text = { Text(direction.title) },
                            onClick = {
                                directionId = direction.id
                                directionExpanded = false
                            }
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Text("Роль: ")
                UserRole.entries.forEach { option ->
                    FilterChip(
                        selected = role == option,
                        onClick = { role = option },
                        label = { Text(option.label) }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
            }
            Button(
                onClick = {
                    onAdd(name, email, pass, role, directionId.takeIf { role != UserRole.ADMIN })
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Создать")
            }
        }
    }
}

// Вкладка предметов.
@Composable
fun SubjectsTab(
    subjects: List<SubjectCard>,
    viewModel: AdminViewModel,
    canCreateOrDelete: Boolean = true
) {
    var showAddForm by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<SubjectCard?>(null) }
    val materialsState by viewModel.materialsState.collectAsState()
    val materialSubject = subjects.firstOrNull { it.subjectId == materialsState.subjectId }
    var testsSubject by remember { mutableStateOf<SubjectCard?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (canCreateOrDelete) {
            Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (showAddForm) "Скрыть форму" else "Добавить предмет")
            }
            if (showAddForm) {
                AddSubjectForm(onAdd = { title, desc ->
                    viewModel.addSubject(title, desc, "", 20, 10)
                    showAddForm = false
                })
            }
        } else {
            Text(
                text = "Предметы и их настройки. Создание и удаление предметов доступно " +
                    "только администратору.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(subjects, key = { it.subjectId }) { subject ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(subject.title, fontWeight = FontWeight.Bold)
                            Text(
                                subject.description.orEmpty().ifBlank { "Папка для тестов" },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        IconButton(onClick = { editingSubject = subject }) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Редактировать",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { testsSubject = subject }) {
                            Icon(
                                Icons.Default.List,
                                contentDescription = "Тесты",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (canCreateOrDelete) {
                            IconButton(onClick = { viewModel.deleteSubject(subject) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Удалить",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        if (materialSubject != null) {
            MaterialsDialog(
                subject = materialSubject,
                viewModel = viewModel,
                onClose = viewModel::closeMaterials
            )
        }

        testsSubject?.let { subject ->
            AssessmentManagerDialog(
                subject = subject,
                viewModel = viewModel,
                onClose = { testsSubject = null }
            )
        }

        editingSubject?.let { subject ->
            EditSubjectDialog(
                subject = subject,
                onSave = { updated, title, description ->
                    viewModel.updateSubject(
                        updated,
                        title,
                        description,
                        deadlineInput(updated.availableUntil),
                        updated.durationMinutes,
                        updated.questionsCount
                    )
                    editingSubject = null
                },
                onDismiss = { editingSubject = null }
            )
        }
    }
}

// Форма создания предмета.
@Composable
fun AddSubjectForm(onAdd: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Название предмета") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = desc,
                onValueChange = { desc = it },
                label = { Text("Описание") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { onAdd(title, desc) },
                modifier = Modifier.fillMaxWidth(),
                enabled = title.isNotBlank()
            ) {
                Text("Создать")
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Предмет — папка. Тесты и их параметры добавляются внутри предмета.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// Вкладка вопросов: банк предмета и его тестов.
@Composable
fun QuestionsTab(subjects: List<SubjectCard>, viewModel: AdminViewModel) {
    var selectedSubject by remember { mutableStateOf<SubjectCard?>(null) }
    var selectedTest by remember { mutableStateOf<AssessmentEntity?>(null) }
    var questionText by remember { mutableStateOf("") }
    var editingQuestion by remember { mutableStateOf<QuestionEntity?>(null) }
    var showQuestionForm by remember { mutableStateOf(false) }
    var showGenerationDialog by remember { mutableStateOf(false) }

    val questions by viewModel.questions.collectAsState()
    val generationStates by viewModel.generationStates.collectAsState()
    val assessmentsBySubject by viewModel.assessments.collectAsState()

    val tests = selectedSubject?.let { subject ->
        assessmentsBySubject[subject.subjectId].orEmpty().filterNot { it.isDefault }
    }.orEmpty()

    LaunchedEffect(selectedSubject?.subjectId) {
        selectedSubject?.let { subject ->
            viewModel.loadAssessments(subject.subjectId)
        }
    }

    LaunchedEffect(selectedSubject?.subjectId, selectedTest?.id) {
        val subject = selectedSubject
        val test = selectedTest
        if (subject != null && test != null) {
            viewModel.loadQuestionsForSubject(subject.subjectId, test.id)
        }
    }

    val examQuestionsCount = selectedTest?.let { test ->
        if (test.questionsCount in 1..questions.size) test.questionsCount else questions.size
    } ?: 0

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        when {
            selectedSubject == null -> {
                Text(
                    "Выберите предмет, затем тест внутри него:",
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(subjects, key = { it.subjectId }) { subject ->
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            onClick = {
                                selectedSubject = subject
                                selectedTest = null
                            }
                        ) {
                            Text(subject.title, modifier = Modifier.padding(16.dp))
                        }
                    }
                }
            }

            selectedTest == null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        selectedSubject = null
                        selectedTest = null
                    }) { Text("Назад") }
                    Text("Предмет: ${selectedSubject!!.title}", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Выберите тест:", fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))

                if (tests.isEmpty()) {
                    Text(
                        "В этом предмете пока нет тестов. Создайте тест на вкладке «Предметы».",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(tests, key = { it.id }) { test ->
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                onClick = { selectedTest = test }
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(test.title, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Вопросов: ${test.questionsCount} · ${test.durationMinutes} мин",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                val subject = selectedSubject!!
                val test = selectedTest!!
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        selectedTest = null
                        editingQuestion = null
                        questionText = ""
                    }) { Text("Назад") }
                    Column {
                        Text(subject.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Тест: ${test.title}", fontSize = 12.sp)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showQuestionForm = !showQuestionForm
                            editingQuestion = null
                            questionText = ""
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (showQuestionForm) "Скрыть форму" else "Добавить вопрос",
                            fontSize = 12.sp
                        )
                    }
                    OutlinedButton(
                        onClick = { showGenerationDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сгенерировать ИИ", fontSize = 12.sp)
                    }
                }

                val generationJob = generationStates[test.id]
                if (generationJob != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    GenerationBanner(
                        job = generationJob,
                        onOpen = { showGenerationDialog = true },
                        onDismiss = { viewModel.dismissGeneration(test.id) },
                        onCancel = { viewModel.cancelGeneration(subject.subjectId, test.id) }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (showQuestionForm || editingQuestion != null) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = if (editingQuestion == null) "Новый вопрос" else "Редактирование вопроса",
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = questionText,
                                onValueChange = { questionText = it },
                                label = { Text("Текст вопроса") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (questionText.isNotBlank()) {
                                            if (editingQuestion == null) {
                                                viewModel.addQuestion(
                                                    subject.subjectId,
                                                    test.id,
                                                    questionText
                                                )
                                            } else {
                                                viewModel.updateQuestion(
                                                    editingQuestion!!.copy(text = questionText)
                                                )
                                                editingQuestion = null
                                            }
                                            questionText = ""
                                            showQuestionForm = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (editingQuestion == null) "Добавить" else "Сохранить")
                                }
                                if (editingQuestion != null) {
                                    OutlinedButton(
                                        onClick = {
                                            editingQuestion = null
                                            questionText = ""
                                            showQuestionForm = false
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Отмена")
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Text("Вопросы теста (${questions.size}):", fontWeight = FontWeight.Bold)
                Text(
                    text = "В тест попадёт $examQuestionsCount случайных вопросов",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(questions, key = { it.id }) { question ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp).fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    if (question.isGenerated) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "ИИ",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = question.text,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = {
                                            editingQuestion = question
                                            questionText = question.text
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("Изменить", fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = { viewModel.deleteQuestion(question) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            "Удалить",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val dialogSubject = selectedSubject
        val dialogTest = selectedTest
        if (showGenerationDialog && dialogSubject != null && dialogTest != null) {
            GenerateQuestionsDialog(
                subject = dialogSubject,
                assessment = dialogTest,
                viewModel = viewModel,
                onClose = { showGenerationDialog = false }
            )
        }
    }
}

// Диалог тестов предмета: список, создание и материалы.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssessmentManagerDialog(
    subject: SubjectCard,
    viewModel: AdminViewModel,
    onClose: () -> Unit
) {
    val assessmentsBySubject by viewModel.assessments.collectAsState()
    val materialsByAssessment by viewModel.assessmentMaterials.collectAsState()
    // Тест по умолчанию — служебная обёртка предмета, в списке тестов не нужен.
    val tests = assessmentsBySubject[subject.subjectId].orEmpty()
        .filterNot { it.isDefault }
    var editing by remember { mutableStateOf<AssessmentEntity?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var uploadTarget by remember { mutableStateOf<AssessmentEntity?>(null) }

    LaunchedEffect(subject.subjectId) {
        viewModel.loadAssessments(subject.subjectId)
    }

    LaunchedEffect(tests.map { it.id }) {
        tests.forEach { test ->
            viewModel.loadAssessmentMaterials(subject.subjectId, test.id)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = uploadTarget
        if (uri != null && target != null) {
            viewModel.uploadAssessmentMaterial(subject.subjectId, target.id, uri)
        }
        uploadTarget = null
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Тесты предмета «${subject.title}»") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (tests.isEmpty()) {
                    Text(
                        "Тестов пока нет. Добавьте тест и прикрепите к нему материал.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                tests.forEach { test ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(test.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(
                                    "Попыток: ${test.maxAttempts ?: "без ограничения"} · " +
                                        "Вопросов: ${test.questionsCount} · ${test.durationMinutes} мин",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { editing = test; showForm = true }) {
                                Icon(Icons.Default.Edit, contentDescription = "Изменить тест")
                            }
                            IconButton(onClick = {
                                uploadTarget = test
                                picker.launch("application/pdf")
                            }) {
                                Icon(Icons.Default.AttachFile, contentDescription = "Материал теста")
                            }
                            IconButton(onClick = { viewModel.deleteAssessment(subject.subjectId, test) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Удалить тест",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        val attached = materialsByAssessment[test.id].orEmpty()
                        if (attached.isNotEmpty()) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                                attached.forEach { material ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.AttachFile,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                material.originalName,
                                                fontSize = 11.sp,
                                                maxLines = 1
                                            )
                                            Text(
                                                "${(material.sizeBytes / 1024).coerceAtLeast(1)} КБ · ${material.status}",
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                viewModel.deleteAssessmentMaterial(
                                                    subject.subjectId,
                                                    test.id,
                                                    material.id
                                                )
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Удалить материал",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (!showForm) {
                    TextButton(onClick = { editing = null; showForm = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Добавить тест")
                    }
                } else {
                    AssessmentForm(
                        initial = editing,
                        onCancel = { showForm = false; editing = null },
                        onSave = { title, description, questions, duration, attempts, deadline, passing ->
                            if (editing == null) {
                                viewModel.createAssessment(
                                    subject.subjectId,
                                    title,
                                    description,
                                    questions,
                                    duration,
                                    attempts,
                                    deadline,
                                    passing
                                )
                            } else {
                                viewModel.updateAssessment(
                                    subject.subjectId,
                                    editing!!,
                                    title,
                                    description,
                                    questions,
                                    duration,
                                    attempts,
                                    deadline,
                                    passing
                                )
                            }
                            showForm = false
                            editing = null
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("Закрыть") }
        }
    )
}

// Форма теста: название, число вопросов, время и дедлайн.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssessmentForm(
    initial: AssessmentEntity?,
    onCancel: () -> Unit,
    onSave: (String, String, Int, Int, Int?, String, Int) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }
    var questions by remember { mutableStateOf((initial?.questionsCount ?: 10).toString()) }
    var duration by remember { mutableStateOf((initial?.durationMinutes ?: 20).toString()) }
    var attempts by remember { mutableStateOf(initial?.maxAttempts?.toString() ?: "") }
    var deadline by remember { mutableStateOf(deadlineInput(initial?.availableUntil)) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            if (initial == null) "Новый тест" else "Изменить тест",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Название теста") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Описание") },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = questions,
                onValueChange = { questions = it.filter(Char::isDigit) },
                label = { Text("Вопросов") },
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = duration,
                onValueChange = { duration = it.filter(Char::isDigit) },
                label = { Text("Минут") },
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedTextField(
            value = attempts,
            onValueChange = { attempts = it.filter(Char::isDigit) },
            label = { Text("Попыток") },
            placeholder = { Text("без ограничения") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = deadline,
            onValueChange = { deadline = it },
            label = { Text("Дедлайн ДД.ММ.ГГГГ") },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onCancel) { Text("Отмена") }
            TextButton(
                onClick = {
                    onSave(
                        title,
                        description,
                        questions.toIntOrNull() ?: 10,
                        duration.toIntOrNull() ?: 20,
                        attempts.toIntOrNull(),
                        deadline,
                        60
                    )
                }
            ) { Text("Сохранить") }
        }
    }
}
