package ru.ritg.assessmentvt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import ru.ritg.assessmentvt.ui.auth.LoginScreen
import ru.ritg.assessmentvt.ui.disciplines.DisciplineDetailScreen
import ru.ritg.assessmentvt.ui.disciplines.DisciplinesScreen
import ru.ritg.assessmentvt.ui.exam.ExamScreen
import ru.ritg.assessmentvt.ui.theme.AssessmentAppVtTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AssessmentAppVtTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()

                    // Навигация по приложению
                    NavHost(navController = navController, startDestination = "login") {

                        // 1. Экран входа
                        composable("login") {
                            LoginScreen(
                                onNavigateToRegister = {
                                    // Пока оставим заглушку, так как экран регистрации еще не сделан
                                },
                                onLoginClick = { email, pass ->
                                    // Временная заглушка: просто переходим на экран дисциплин
                                    // Позже здесь будет вызов viewModel.login(email, pass)
                                    navController.navigate("disciplines") {
                                        // Очищаем стек навигации, чтобы после входа нельзя было вернуться на экран логина кнопкой "Назад"
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            )
                        }

                        // 2. Экран со списком дисциплин
                        composable("disciplines") {
                            DisciplinesScreen(
                                onDisciplineClick = { id ->
                                    navController.navigate("discipline_detail/$id")
                                }
                            )
                        }

                        // 3. Экран деталей дисциплины (О дисциплине)
                        composable("discipline_detail/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            DisciplineDetailScreen(
                                disciplineTitle = "Тестирование программного обеспечения (ID: $id)",
                                onStartTest = {
                                    navController.navigate("exam/$id")
                                }
                            )
                        }

                        // 4. Экран прохождения теста (Экзамен)
                        composable("exam/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            ExamScreen(
                                disciplineId = id,
                                onFinish = {
                                    // Возвращаемся на список дисциплин
                                    navController.popBackStack(
                                        route = "disciplines",
                                        inclusive = false
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}