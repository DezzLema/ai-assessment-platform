package ru.ritg.assessmentritg.ui.disciplines

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.ritg.assessmentritg.ui.viewmodels.SubjectTestsData
import ru.ritg.assessmentritg.ui.viewmodels.MainViewModel
import ru.ritg.assessmentritg.ui.viewmodels.UiState

/**
 * Экран предмета: все тесты, которые лежат в этой папке.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubjectTestsScreen(
    subjectId: String,
    onTestClick: (String) -> Unit,
    onBackClick: () -> Unit = {},
    viewModel: MainViewModel = hiltViewModel()
) {
    val state by viewModel.subjectTestsState.collectAsState()

    LaunchedEffect(subjectId) {
        viewModel.loadSubjectTests(subjectId)
    }

    val data = (state as? UiState.Success<SubjectTestsData>)?.data

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = data?.title ?: "Предмет",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            Text(
                text = "Тесты",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            when (val current = state) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }

                is UiState.Error -> {
                    Text(
                        text = "Ошибка: ${current.message}",
                        color = MaterialTheme.colorScheme.error
                    )
                }

                is UiState.Success -> {
                    if (current.data.tests.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "В этом предмете пока нет тестов",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(current.data.tests) { test ->
                                DisciplineCard(test, onClick = { onTestClick(test.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}
