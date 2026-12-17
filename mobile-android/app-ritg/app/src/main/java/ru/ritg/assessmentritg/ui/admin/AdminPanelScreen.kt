package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Directions
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.ui.admin.results.AdminResultsTab
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandFieldLabel
import ru.ritg.assessmentritg.ui.components.BrandPrimaryButton
import ru.ritg.assessmentritg.ui.components.BrandSectionEyebrow
import ru.ritg.assessmentritg.ui.components.OnResume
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
    val currentRole by viewModel.currentRole.collectAsState()
    // Преподаватель (TEACHER) не управляет пользователями и не создаёт/удаляет аттестации:
    // сервер такие действия отклонит, поэтому вкладки и кнопки ему не показываем.
    val isAdmin = currentRole == null || currentRole == MobileSyncRepository.ROLE_ADMIN
    val tabs = remember(isAdmin) {
        if (isAdmin) {
            listOf("Сотрудники", "Аттестации", "Вопросы", "Результаты", "ИИ")
        } else {
            // Раздел ИИ — только для администратора.
            listOf("Аттестации", "Вопросы", "Результаты")
        }
    }

    val users by viewModel.users.collectAsState()
    val subjects by viewModel.subjects.collectAsState()
    val operationError by viewModel.operationError.collectAsState()
    val generationMessage by viewModel.generationMessage.collectAsState()

    // Первый показ и каждый возврат в приложение — свежие данные с сервера.
    OnResume {
        viewModel.loadUsers()
        viewModel.loadSubjects()
        // Генерация на сервере продолжается и в фоне: возобновляем опрос задания.
        viewModel.restoreGenerationJobs()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Overline("Рабочее место методиста")
                        Text(
                            text = "Админ-панель",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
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
                .navigationBarsPadding()
        ) {
            AdminTabs(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Сервер отклонил изменение (или недоступен) — локальные данные не менялись.
            operationError?.let { message ->
                ServerErrorBanner(message = message, onDismiss = viewModel::dismissError)
            }

            // Итог генерации: не ошибка, поэтому отдельная нейтральная плашка.
            generationMessage?.let { message ->
                GenerationNotice(
                    message = message,
                    onDismiss = viewModel::dismissGenerationMessage
                )
            }

            when (selectedTab) {
                0 -> if (isAdmin) {
                    UsersTab(users, viewModel, canManageUsers = true)
                } else {
                    SubjectsTab(subjects, viewModel, canCreateOrDelete = false)
                }

                1 -> SubjectsTab(
                    subjects = subjects,
                    viewModel = viewModel,
                    canCreateOrDelete = isAdmin
                )

                2 -> QuestionsTab(subjects, viewModel)
                3 -> AdminResultsTab()
                4 -> if (isAdmin) AiSettingsTab()
            }
        }
    }
}

@Composable
private fun ServerErrorBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text("OK", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

@Composable
private fun AdminTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tabs.forEachIndexed { index, title ->
            val selected = index == selectedIndex
            Surface(
                onClick = { onSelect(index) },
                shape = CircleShape,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = if (selected) {
                    null
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                }
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun AddPillButton(
    expanded: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        shape = CircleShape,
        modifier = Modifier.height(38.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (expanded) "Скрыть" else "Добавить",
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
fun UsersTab(
    users: List<UserEntity>,
    viewModel: AdminViewModel,
    canManageUsers: Boolean = true
) {
    var showAddForm by remember { mutableStateOf(false) }
    val directionTitles by viewModel.directionTitles.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    BrandSectionEyebrow("Учётные записи")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${users.size} " +
                            pluralRu(users.size, "сотрудник", "сотрудника", "сотрудников"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                if (canManageUsers) {
                    AddPillButton(
                        expanded = showAddForm,
                        onClick = { showAddForm = !showAddForm }
                    )
                }
            }
        }

        if (!canManageUsers) {
            item {
                Text(
                    text = "Список сотрудников. Создание и удаление учётных записей доступно " +
                        "только администратору.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (showAddForm && canManageUsers) {
            item {
                AddUserForm(
                    // Названия направлений приходят с сервера; локальный список — офлайн-фолбэк.
                    directionOptions = directionTitles.ifEmpty { Directions.list },
                    onAdd = { name, email, pass, role, direction ->
                        viewModel.addUser(name, email, pass, role, direction)
                        showAddForm = false
                    }
                )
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
                        Spacer(Modifier.height(3.dp))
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
                        Spacer(Modifier.height(10.dp))
                        StatusPill(
                            text = roleLabel(user.role),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (canManageUsers) {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddUserForm(
    onAdd: (String, String, String, String, String) -> Unit,
    directionOptions: List<String> = Directions.list
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("STUDENT") }
    var direction by remember {
        mutableStateOf(directionOptions.firstOrNull() ?: Directions.default)
    }
    var directionExpanded by remember { mutableStateOf(false) }

    BrandCard {
        BrandSectionEyebrow("Новый сотрудник")
        Spacer(Modifier.height(14.dp))

        BrandFieldLabel("ФИО")
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            placeholder = { Text("Иванов Иван Иванович") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(12.dp))

        BrandFieldLabel("Корпоративная почта")
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            placeholder = { Text("employee@ritg.ru") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(12.dp))

        BrandFieldLabel("Пароль")
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            placeholder = { Text("Временный пароль") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(12.dp))

        BrandFieldLabel("Отдел / специализация")
        ExposedDropdownMenuBox(
            expanded = directionExpanded,
            onExpandedChange = { directionExpanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = direction,
                onValueChange = {},
                readOnly = true,
                placeholder = { Text("Выберите направление") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = directionExpanded)
                },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = brandFieldColors()
            )
            ExposedDropdownMenu(
                expanded = directionExpanded,
                onDismissRequest = { directionExpanded = false }
            ) {
                directionOptions.forEach { item ->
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

        Spacer(Modifier.height(14.dp))
        BrandFieldLabel("Роль")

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

        Spacer(Modifier.height(16.dp))

        BrandPrimaryButton(
            text = "Создать учётную запись",
            onClick = { onAdd(name, email, pass, role, direction) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

@Composable
fun SubjectsTab(
    subjects: List<SubjectEntity>,
    viewModel: AdminViewModel,
    canCreateOrDelete: Boolean = true
) {
    var showAddForm by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<SubjectEntity?>(null) }
    val materialsState by viewModel.materialsState.collectAsState()
    val materialSubject = subjects.firstOrNull { it.id == materialsState.subjectId }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        BrandSectionEyebrow("Банк аттестаций")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${subjects.size} " +
                                pluralRu(subjects.size, "аттестация", "аттестации", "аттестаций"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    if (canCreateOrDelete) {
                        AddPillButton(
                            expanded = showAddForm,
                            onClick = { showAddForm = !showAddForm }
                        )
                    }
                }
            }

            if (!canCreateOrDelete) {
                item {
                    Text(
                        text = "Настройки и материалы аттестаций. Создание и удаление доступно " +
                            "только администратору.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showAddForm && canCreateOrDelete) {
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
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = buildString {
                                    if (subject.availableFrom.isNotBlank()) {
                                        append("С ${subject.availableFrom} · ")
                                    }
                                    append("Срок: ${subject.deadline.ifBlank { "не задан" }}")
                                    append(" · вопросов: ${subject.questionsCount}")
                                    append(" · ${subject.timeLimitMinutes} мин")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { editingSubject = subject }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Редактировать",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { viewModel.openMaterials(subject.id) }) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = "Материалы",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (canCreateOrDelete) {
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
        BrandSectionEyebrow("Новая аттестация")
        Spacer(Modifier.height(14.dp))

        BrandFieldLabel("Название")
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            placeholder = { Text("Например, «Инженерная безопасность»") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(12.dp))

        BrandFieldLabel("Описание")
        OutlinedTextField(
            value = desc,
            onValueChange = { desc = it },
            placeholder = { Text("Коротко о содержании аттестации") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(12.dp))

        BrandFieldLabel("Срок прохождения")
        OutlinedTextField(
            value = deadline,
            onValueChange = { deadline = it },
            placeholder = { Text("ДД.ММ.ГГГГ") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )
        Spacer(Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                BrandFieldLabel("Время, мин")
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it.filter(Char::isDigit) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                BrandFieldLabel("Вопросов")
                OutlinedTextField(
                    value = count,
                    onValueChange = { count = it.filter(Char::isDigit) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = brandFieldColors()
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        BrandPrimaryButton(
            text = "Создать аттестацию",
            onClick = {
                onAdd(
                    title,
                    desc,
                    deadline,
                    time.toIntOrNull() ?: 20,
                    count.toIntOrNull() ?: 10
                )
            }
        )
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
    val generationStates by viewModel.generationStates.collectAsState()

    val examQuestionsCount = selectedSubject?.let { subject ->
        if (subject.questionsCount in 1..questions.size) subject.questionsCount else questions.size
    } ?: 0

    LaunchedEffect(selectedSubject) {
        selectedSubject?.let { subject ->
            viewModel.loadQuestionsForSubject(subject.id)
            // Задание могло остаться с прошлого визита: восстанавливаем опрос и баннер.
            viewModel.resumeGeneration(subject.id)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        if (selectedSubject == null) {
            BrandSectionEyebrow("Выберите аттестацию")
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    Text("← К списку", color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
            }

            Text(
                text = selectedSubject!!.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        showQuestionForm = !showQuestionForm
                        editingQuestion = null
                        questionText = ""
                    },
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = if (showQuestionForm) "Скрыть" else "Добавить вопрос",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedButton(
                    onClick = {
                        // Диалог лишь показывает состояние: активное задание не сбрасываем.
                        showGenerationDialog = true
                    },
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(
                        text = "Сгенерировать ИИ",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            // Баннер виден и при закрытом диалоге: генерация продолжается на сервере.
            val generationJob = selectedSubject?.let { generationStates[it.id] }
            if (generationJob != null) {
                Spacer(Modifier.height(10.dp))
                GenerationBanner(
                    job = generationJob,
                    onOpen = { showGenerationDialog = true },
                    onDismiss = { selectedSubject?.let { viewModel.dismissGeneration(it.id) } }
                )
            }

            Spacer(Modifier.height(14.dp))

            if (showQuestionForm || editingQuestion != null) {
                BrandCard {
                    BrandSectionEyebrow(if (editingQuestion == null) "Новый вопрос" else "Редактирование")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = questionText,
                        onValueChange = { questionText = it },
                        placeholder = { Text("Текст вопроса") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = brandFieldColors()
                    )
                    Spacer(Modifier.height(12.dp))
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
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = CircleShape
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
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = CircleShape
                            ) {
                                Text("Отмена")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            SectionHeader(text = "Банк вопросов", trailing = "${questions.size}")
            Spacer(Modifier.height(4.dp))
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(questions, key = { it.id }) { question ->
                    BrandCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (question.isGenerated) {
                                StatusPill(
                                    text = "ИИ",
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = question.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = {
                                editingQuestion = question
                                questionText = question.text
                            }) {
                                Text(
                                    "Изменить",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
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
