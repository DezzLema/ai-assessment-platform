package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.ai.AiModelInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsTab(viewModel: AiSettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    var apiKeyInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            text = "Настройки ИИ",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Модели для генерации вопросов и проверки ответов",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(16.dp))

        ModelSelectorCard(
            title = "Генерация вопросов",
            subtitle = "Создаёт вопросы по прикреплённым материалам теста",
            models = state.generationModels,
            selectedModelId = state.generationModelId,
            enabled = state.canEdit && !state.isSaving,
            onSelect = viewModel::setGenerationModel
        )

        Spacer(modifier = Modifier.height(12.dp))

        ModelSelectorCard(
            title = "Проверка ответов",
            subtitle = "Проверяет ответы сотрудника после завершения аттестации",
            models = state.evaluationModels,
            selectedModelId = state.evaluationModelId,
            enabled = state.canEdit && !state.isSaving,
            onSelect = viewModel::setEvaluationModel
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = viewModel::load,
                enabled = !state.isLoading
            ) {
                Text("Обновить список")
            }
            if (state.isLoading || state.isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (state.isLoading) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Загружаем модели с сервера…",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!state.isLoading && !state.canEdit) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Список моделей появится после входа и синхронизации с сервером.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        state.error?.let { message ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error
            )
        }

        state.status?.let { message ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "API-ключ облачной модели",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (state.hasApiKey) {
                        "Ключ задан: ${state.apiKeyHint ?: "сохранён на сервере"}"
                    } else {
                        "Ключ не задан. Будет использован ключ из окружения сервера, если он настроен."
                    },
                    fontSize = 12.sp,
                    color = if (state.hasApiKey) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Новый API-ключ") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = state.canEdit && !state.isSavingKey,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            viewModel.saveApiKey(apiKeyInput)
                            apiKeyInput = ""
                        },
                        enabled = state.canEdit && !state.isSavingKey && apiKeyInput.isNotBlank()
                    ) {
                        Text("Сохранить ключ")
                    }
                    if (state.hasApiKey) {
                        OutlinedButton(
                            onClick = viewModel::clearApiKey,
                            enabled = state.canEdit && !state.isSavingKey,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Удалить ключ")
                        }
                    }
                    if (state.isSavingKey) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Ключ хранится зашифрованным на сервере и не возвращается в приложение целиком.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Как это работает",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Модель работает в облаке за сервером: приложение отправляет " +
                        "запрос, а генерацию вопросов и проверку ответов выполняет ai-agent " +
                        "на сервере. API-ключ хранится только на сервере и в приложение " +
                        "не попадает. Модели и промпты настраивает администратор в " +
                        "веб-админке; здесь показаны модели, которые применяет сервер.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSelectorCard(
    title: String,
    subtitle: String,
    models: List<AiModelInfo>,
    selectedModelId: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = models.firstOrNull { it.id == selectedModelId } ?: models.firstOrNull()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            ExposedDropdownMenuBox(
                expanded = expanded && models.isNotEmpty(),
                onExpandedChange = { expanded = enabled && models.isNotEmpty() && it }
            ) {
                OutlinedTextField(
                    value = selected?.title ?: "Модель не выбрана",
                    onValueChange = {},
                    readOnly = true,
                    enabled = enabled && models.isNotEmpty(),
                    label = { Text("Модель") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = expanded && models.isNotEmpty(),
                    onDismissRequest = { expanded = false }
                ) {
                    models.forEach { model ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(model.title, fontSize = 14.sp)
                                    Text(
                                        model.description,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            onClick = {
                                onSelect(model.id)
                                expanded = false
                            }
                        )
                    }
                }
            }

            if (selected != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = selected.description,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
