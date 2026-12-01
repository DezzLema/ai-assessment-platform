package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Directions
import ru.ritg.assessmentritg.ui.admin.results.AdminResultsTab
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.Overline
import ru.ritg.assessmentritg.ui.components.SectionHeader
import ru.ritg.assessmentritg.ui.components.StatusPill
import ru.ritg.assessmentritg.ui.components.brandFieldColors
import ru.ritg.assessmentritg.ui.viewmodels.AdminViewModel
import ru.ritg.assessmentritg.utils.pluralRu
import ru.ritg.assessmentritg.utils.roleLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    onLogout: () -> Unit,
    viewModel: AdminViewModel = hiltViewModel()
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Сотрудники", "Аттестации", "Вопросы", "Результаты", "ИИ")

    val users by viewModel.users.collectAsState()
    val subjects by viewModel.subjects.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.loadUsers()
        viewModel.loadSubjects()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Overline("Рабочее место методиста")
                        Text(
                            text = "Панель управления",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onLogout) {
                        Icon(
                            imageVector = Icons.Default.ExitToApp,
                            contentDescription = "Выйти",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Overline("Учётные записи")
                    Text(
                        text = "${users.size} " +
                            pluralRu(users.size, "сотрудник", "сотрудника", "сотрудников"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                Button(
                    onClick = { showAddForm = !showAddForm },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (showAddForm) "Скрыть" else "Добавить")
                }
            }
        }

        if (showAddForm) {
            item {
                AddUserForm(onAdd = { name, email, pass, role, direction ->
                    viewModel.addUser(name, email, pass, role, direction)
                    showAddForm = false
                })
            }
        }

        items(users) { user ->
            BrandCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = user.fullName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = user.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (user.direction.isNotBlank()) {
                            Text(
                                text = user.direction,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        StatusPill(
                            text = roleLabel(user.role),
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    IconButton(onClick = { viewModel.deleteUser(user.id) }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Удалить",
                            tint = MaterialTheme.colorScheme.error
                        )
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

    BrandCard {
        Overline("Новый сотрудник")
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("ФИО") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Корпоративная почта") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text("Пароль") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(8.dp))

        ExposedDropdownMenuBox(
            expanded = directionExpanded,
            onExpandedChange = { directionExpanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = direction,
                onValueChange = {},
                readOnly = true,
                label = { Text("Направление деятельности") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = directionExpanded)
                },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                shape = RoundedCornerShape(6.dp),
                colors = brandFieldColors()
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

        Spacer(Modifier.height(10.dp))
        Overline("Роль")
        Spacer(Modifier.height(6.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoleChip(
                label = "Сотрудник",
                selected = role == "STUDENT",
                onClick = { role = "STUDENT" }
            )
            RoleChip(
                label = "Методист",
                selected = role == "TEACHER",
                onClick = { role = "TEACHER" }
            )
            RoleChip(
                label = "Администратор",
                selected = role == "ADMIN",
                onClick = { role = "ADMIN" }
            )
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = { onAdd(name, email, pass, role, direction) },
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text("Создать учётную запись", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(4.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

@Composable
fun SubjectsTab(subjects: List<SubjectEntity>, viewModel: AdminViewModel) {
    var showAddForm by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    val materialsState by viewModel.materialsState.collectAsState()
    val materialSubject = subjects.firstOrNull { it.id == materialsState.subjectId }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Overline("Банк аттестаций")
                        Text(
                            text = "${subjects.size} " +
                                pluralRu(subjects.size, "аттестация", "аттестации", "аттестаций"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Button(
                        onClick = { showAddForm = !showAddForm },
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (showAddForm) "Скрыть" else "Добавить")
                    }
                }
            }

            if (showAddForm) {
                item {
                    AddSubjectForm(onAdd = { title, desc, deadline, time, count ->
                        viewModel.addSubject(title, desc, deadline, time, count)
                        showAddForm = false
                    })
                }
            }

            items(subjects) { subject ->
                BrandCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = subject.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Срок: ${subject.deadline.ifBlank { "не задан" }} · " +
                                    "вопросов: ${subject.questionsCount} · ${subject.timeLimitMinutes} мин",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { editingSubject = subject }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Редактировать",
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        IconButton(onClick = { viewModel.openMaterials(subject.id) }) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = "Материалы",
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        IconButton(onClick = { viewModel.deleteSubject(subject) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Удалить",
                                tint = MaterialTheme.colorScheme.error
                            )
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

    BrandCard {
        Overline("Новая аттестация")
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Название аттестации") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = desc,
            onValueChange = { desc = it },
            label = { Text("Описание") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = deadline,
            onValueChange = { deadline = it },
            label = { Text("Срок прохождения (ДД.ММ.ГГГГ)") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(6.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = time,
                onValueChange = { time = it.filter(Char::isDigit) },
                label = { Text("Время (мин)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(6.dp),
                colors = brandFieldColors()
            )
            OutlinedTextField(
                value = count,
                onValueChange = { count = it.filter(Char::isDigit) },
                label = { Text("Вопросов") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(6.dp),
                colors = brandFieldColors()
            )
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = {
                onAdd(
                    title,
                    desc,
                    deadline,
                    time.toIntOrNull() ?: 20,
                    count.toIntOrNull() ?: 10
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text("Создать аттестацию", style = MaterialTheme.typography.labelLarge)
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

    LaunchedEffect(selectedSubject) {
        selectedSubject?.let { subject ->
            viewModel.loadQuestionsForSubject(subject.id)
            viewModel.clearGenerationState()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (selectedSubject == null) {
            Overline("Выберите аттестацию")
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(subjects) { subject ->
                    BrandCard(onClick = { selectedSubject = subject }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = subject.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${subject.questionsCount} вопр.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    selectedSubject = null
                    editingQuestion = null
                    questionText = ""
                }) {
                    Text("← К списку", color = MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.weight(1f))
            }

            Text(
                text = selectedSubject!!.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        showQuestionForm = !showQuestionForm
                        editingQuestion = null
                        questionText = ""
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(6.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline
                    )
                ) {
                    Text(
                        text = if (showQuestionForm) "Скрыть" else "Добавить вопрос",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedButton(
                    onClick = {
                        viewModel.clearGenerationState()
                        showGenerationDialog = true
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(6.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.tertiary
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.tertiary
                    )
                ) {
                    Text(
                        text = "Сгенерировать ИИ",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (showQuestionForm || editingQuestion != null) {
                BrandCard {
                    Overline(if (editingQuestion == null) "Новый вопрос" else "Редактирование")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = questionText,
                        onValueChange = { questionText = it },
                        label = { Text("Текст вопроса") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        colors = brandFieldColors()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (questionText.isNotBlank()) {
                                    if (editingQuestion == null) {
                                        viewModel.addQuestion(selectedSubject!!.id, questionText)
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
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(6.dp)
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
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text("Отмена")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            SectionHeader(text = "Банк вопросов", trailing = "${questions.size}")
            Spacer(Modifier.height(2.dp))
            Text(
                text = "В аттестацию попадёт $examQuestionsCount " +
                    pluralRu(
                        examQuestionsCount,
                        "случайный вопрос",
                        "случайных вопроса",
                        "случайных вопросов"
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(questions, key = { it.id }) { question ->
                    BrandCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (question.isGenerated) {
                                StatusPill(
                                    text = "ИИ",
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = question.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                editingQuestion = question
                                questionText = question.text
                            }) {
                                Text("Изменить", style = MaterialTheme.typography.labelMedium)
                            }
                            TextButton(onClick = { viewModel.deleteQuestion(question) }) {
                                Text(
                                    text = "Удалить",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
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
