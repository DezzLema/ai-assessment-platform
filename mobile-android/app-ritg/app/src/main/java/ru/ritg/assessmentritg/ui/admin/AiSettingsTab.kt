package ru.ritg.assessmentritg.ui.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.data.ai.AiModelInfo
import ru.ritg.assessmentritg.ui.components.BrandCard
import ru.ritg.assessmentritg.ui.components.BrandFieldLabel
import ru.ritg.assessmentritg.ui.components.BrandSectionEyebrow
import ru.ritg.assessmentritg.ui.components.Overline
import ru.ritg.assessmentritg.ui.components.brandFieldColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsTab(viewModel: AiSettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        BrandSectionEyebrow("Модели")
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Настройки ИИ",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Модели для генерации вопросов и проверки ответов",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(16.dp))

        ModelSelectorCard(
            title = "Генерация вопросов",
            subtitle = "Создаёт вопросы по прикреплённым материалам аттестации",
            models = state.generationModels,
            selectedModelId = state.generationModelId,
            onSelect = viewModel::setGenerationModel
        )

        Spacer(Modifier.height(12.dp))

        ModelSelectorCard(
            title = "Проверка ответов",
            subtitle = "Проверяет ответы сотрудника после завершения аттестации",
            models = state.evaluationModels,
            selectedModelId = state.evaluationModelId,
            onSelect = viewModel::setEvaluationModel
        )

        Spacer(Modifier.height(16.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Overline("Как это работает", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Генерация вопросов и проверка ответов выполняются на сервере " +
                        "(ai-agent + Ollama). Модели и промпты настраиваются в веб-админке; " +
                        "здесь показаны модели, которые применяет сервер. Локальных заглушек " +
                        "в рабочем приложении нет.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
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
    selectedModelId: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = models.firstOrNull { it.id == selectedModelId } ?: models.firstOrNull()

    BrandCard {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        BrandFieldLabel("Модель")
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = selected?.title ?: "Модель не выбрана",
                onValueChange = {},
                readOnly = true,
                placeholder = { Text("Выберите модель") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = brandFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                models.forEach { model ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(model.title)
                                Text(
                                    model.description,
                                    style = MaterialTheme.typography.bodySmall,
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
            Spacer(Modifier.height(8.dp))
            Text(
                text = selected.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
