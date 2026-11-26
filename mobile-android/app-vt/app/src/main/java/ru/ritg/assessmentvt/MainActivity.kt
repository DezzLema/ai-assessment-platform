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
import ru.ritg.assessmentvt.ui.MainScreen
import ru.ritg.assessmentvt.ui.auth.LoginScreen
import ru.ritg.assessmentvt.ui.auth.RegisterScreen
import ru.ritg.assessmentvt.ui.disciplines.DisciplineDetailScreen
import ru.ritg.assessmentvt.ui.exam.ExamScreen
import ru.ritg.assessmentvt.ui.theme.AssessmentAppVtTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AssessmentAppVtTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val navController = rememberNavController()

                    NavHost(navController = navController, startDestination = "login") {

                        // 1. Экран входа
                        composable("login") {
                            LoginScreen(
                                onNavigateToRegister = { navController.navigate("register") },
                                onLoginClick = { _, _ ->
                                    navController.navigate("main") {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            )
                        }

                        // 2. Экран регистрации
                        composable("register") {
                            RegisterScreen(
                                onNavigateToLogin = { navController.popBackStack() },
                                onRegisterClick = { _, _, _, _ ->
                                    navController.navigate("main") {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            )
                        }

                        // 3. Главный экран (с нижней навигацией)
                        composable("main") {
                            MainScreen(
                                onDisciplineClick = { id ->
                                    navController.navigate("discipline_detail/$id")
                                },
                                onLogout = {
                                    navController.navigate("login") {
                                        popUpTo("main") { inclusive = true }
                                    }
                                }
                            )
                        }

                        // 4. Экран деталей дисциплины
                        composable("discipline_detail/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            DisciplineDetailScreen(
                                disciplineTitle = "Тестирование программного обеспечения",
                                onStartTest = { navController.navigate("exam/$id") },
                                onBackClick = { navController.popBackStack() }
                            )
                        }

                        // 5. Экран экзамена
                        composable("exam/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            ExamScreen(
                                disciplineId = id,
                                onFinish = {
                                    navController.popBackStack("main", inclusive = false)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}