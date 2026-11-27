package ru.ritg.assessmentvt.ui.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.SubjectEntity
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.model.Directions
import ru.ritg.assessmentvt.ui.admin.results.AdminResultsTab
import ru.ritg.assessmentvt.ui.viewmodels.AdminViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    onLogout: () -> Unit,
    viewModel: AdminViewModel = hiltViewModel()
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Пользователи", "Предметы", "Вопросы", "Результаты", "ИИ")

    val users by viewModel.users.collectAsState()
    val subjects by viewModel.subjects.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.loadUsers()
        viewModel.loadSubjects()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Панель управления", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Default.ExitToApp, contentDescription = "Выйти", tint = MaterialTheme.colorScheme.error)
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

            when (selectedTab) {
                0 -> UsersTab(users, viewModel)
                1 -> SubjectsTab(subjects, viewModel)
                2 -> QuestionsTab(subjects, viewModel)
                3 -> AdminResultsTab()
                4 -> AiSettingsTab()
            }
        }
    }
}

@Composable
fun UsersTab(users: List<UserEntity>, viewModel: AdminViewModel) {
    var showAddForm by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (showAddForm) "Скрыть форму" else "Добавить пользователя")
        }
        if (showAddForm) {
            AddUserForm(onAdd = { name, email, pass, role, direction ->
                viewModel.addUser(name, email, pass, role, direction)
                showAddForm = false
            })
        }
        Spacer(modifier = Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(users) { user ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(user.fullName, fontWeight = FontWeight.Bold)
                            Text("${user.email} • ${user.role}", fontSize = 12.sp)
                            if (user.direction.isNotBlank()) {
                                Text(user.direction, fontSize = 12.sp)
                            }
                        }
                        IconButton(onClick = { viewModel.deleteUser(user.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddUserForm(onAdd: (String, String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("STUDENT") }
    var direction by remember { mutableStateOf(Directions.default) }
    var directionExpanded by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("ФИО") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Пароль") }, modifier = Modifier.fillMaxWidth())
            ExposedDropdownMenuBox(
                expanded = directionExpanded,
                onExpandedChange = { directionExpanded = it },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = direction,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Направление") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = directionExpanded) },
                    modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = directionExpanded,
                    onDismissRequest = { directionExpanded = false }
                ) {
                    Directions.list.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item) },
                            onClick = {
                                direction = item
                                directionExpanded = false
                            }
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Text("Роль: ")
                FilterChip(selected = role == "STUDENT", onClick = { role = "STUDENT" }, label = { Text("Студент") })
                Spacer(modifier = Modifier.width(8.dp))
                FilterChip(selected = role == "TEACHER", onClick = { role = "TEACHER" }, label = { Text("Препод") })
                Spacer(modifier = Modifier.width(8.dp))
                FilterChip(selected = role == "ADMIN", onClick = { role = "ADMIN" }, label = { Text("Админ") })
            }
            Button(onClick = { onAdd(name, email, pass, role, direction) }, modifier = Modifier.fillMaxWidth()) {
                Text("Создать")
            }
        }
    }
}

@Composable
fun SubjectsTab(subjects: List<SubjectEntity>, viewModel: AdminViewModel) {
    var showAddForm by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    val materialsState by viewModel.materialsState.collectAsState()
    val materialSubject = subjects.firstOrNull { it.id == materialsState.subjectId }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (showAddForm) "Скрыть форму" else "Добавить предмет")
        }
        if (showAddForm) {
            AddSubjectForm(onAdd = { title, desc, deadline, time, count ->
                viewModel.addSubject(title, desc, deadline, time, count)
                showAddForm = false
            })
        }
        Spacer(modifier = Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(subjects) { subject ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(subject.title, fontWeight = FontWeight.Bold)
                            Text("Дедлайн: ${subject.deadline} • Вопросов: ${subject.questionsCount}", fontSize = 12.sp)
                        }
                        IconButton(onClick = { editingSubject = subject }) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Редактировать",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { viewModel.openMaterials(subject.id) }) {
                            Icon(
                                Icons.Default.AttachFile,
                                contentDescription = "Материалы",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { viewModel.deleteSubject(subject) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.error)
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

        editingSubject?.let { subject ->
            EditSubjectDialog(
                subject = subject,
                onSave = { updated ->
                    viewModel.updateSubject(updated)
                    editingSubject = null
                },
                onDismiss = { editingSubject = null }
            )
        }
    }
}

@Composable
fun AddSubjectForm(onAdd: (String, String, String, Int, Int) -> Unit) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var deadline by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("20") }
    var count by remember { mutableStateOf("10") }
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название предмета") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Описание") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = deadline, onValueChange = { deadline = it }, label = { Text("Дедлайн (ДД.ММ.ГГГГ)") }, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = time, onValueChange = { time = it }, label = { Text("Время (мин)") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = count, onValueChange = { count = it }, label = { Text("Кол-во вопросов") }, modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = { onAdd(title, desc, deadline, time.toIntOrNull() ?: 20, count.toIntOrNull() ?: 10) }, modifier = Modifier.fillMaxWidth()) {
                Text("Создать")
            }
        }
    }
}

@Composable
fun QuestionsTab(subjects: List<SubjectEntity>, viewModel: AdminViewModel) {
    var selectedSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    var questionText by remember { mutableStateOf("") }
    var editingQuestion by remember { mutableStateOf<QuestionEntity?>(null) }
    var showQuestionForm by remember { mutableStateOf(false) }
    var showGenerationDialog by remember { mutableStateOf(false) }

    val questions by viewModel.questions.collectAsState()

    val examQuestionsCount = selectedSubject?.let { subject ->
        if (subject.questionsCount in 1..questions.size) subject.questionsCount else questions.size
    } ?: 0

    // Когда выбираем предмет, загружаем его вопросы
    LaunchedEffect(selectedSubject) {
        selectedSubject?.let { subject ->
            viewModel.loadQuestionsForSubject(subject.id)
            viewModel.clearGenerationState()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (selectedSubject == null) {
            Text("Выберите предмет для управления вопросами:", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(subjects) { subject ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        onClick = { selectedSubject = subject }
                    ) {
                        Text(subject.title, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedSubject = null; editingQuestion = null; questionText = "" }) { Text("Назад") }
                Text("Предмет: ${selectedSubject!!.title}", fontWeight = FontWeight.Bold)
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
                    Text(if (showQuestionForm) "Скрыть форму" else "Добавить вопрос", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        viewModel.clearGenerationState()
                        showGenerationDialog = true
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Сгенерировать ИИ", fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (showQuestionForm || editingQuestion != null) {
                // Форма добавления/редактирования
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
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
                                        viewModel.addQuestion(selectedSubject!!.id, questionText)
                                    } else {
                                        viewModel.updateQuestion(editingQuestion!!.copy(text = questionText))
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
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("Банк вопросов (${questions.size}):", fontWeight = FontWeight.Bold)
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
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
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
                                Text(question.text)
                            }
                            Row {
                                TextButton(onClick = {
                                    editingQuestion = question
                                    questionText = question.text
                                }) {
                                    Text("Изменить")
                                }
                                TextButton(onClick = { viewModel.deleteQuestion(question) }) {
                                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showGenerationDialog && selectedSubject != null) {
            GenerateQuestionsDialog(
                subject = selectedSubject!!,
                viewModel = viewModel,
                onClose = { showGenerationDialog = false }
            )
        }
    }
}