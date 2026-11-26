package ru.ritg.assessmentvt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.SessionManager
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
                    val context = LocalContext.current
                    val sessionManager = remember { SessionManager(context) }

                    // Создаем корутинный скоуп для вызова suspend-функций из UI
                    val coroutineScope = rememberCoroutineScope()

                    var startDestination by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(Unit) {
                        val isLoggedIn = sessionManager.isLoggedIn.first()
                        startDestination = if (isLoggedIn) "main" else "login"
                    }

                    if (startDestination == null) {
                        return@Surface
                    }

                    val start = startDestination!!

                    NavHost(navController = navController, startDestination = start) {
                        composable("login") {
                            LoginScreen(
                                onNavigateToRegister = { navController.navigate("register") },
                                onLoginClick = { email, _ ->
                                    // Вызываем suspend-функцию внутри корутины
                                    coroutineScope.launch {
                                        sessionManager.saveSession(email, "Иванов Иван")
                                        navController.navigate("main") {
                                            popUpTo("login") { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }
                        composable("register") {
                            RegisterScreen(
                                onNavigateToLogin = { navController.popBackStack() },
                                onRegisterClick = { name, _, email, _ ->
                                    coroutineScope.launch {
                                        sessionManager.saveSession(email, name)
                                        navController.navigate("main") {
                                            popUpTo("login") { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }
                        composable("main") {
                            MainScreen(
                                onDisciplineClick = { id -> navController.navigate("discipline_detail/$id") },
                                onLogout = {
                                    coroutineScope.launch {
                                        sessionManager.clearSession()
                                        navController.navigate("login") {
                                            popUpTo("main") { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }
                        composable("discipline_detail/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            DisciplineDetailScreen(
                                disciplineTitle = "Тестирование программного обеспечения",
                                onStartTest = { navController.navigate("exam/$id") },
                                onBackClick = { navController.popBackStack() }
                            )
                        }
                        composable("exam/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            ExamScreen(
                                disciplineId = id,
                                onFinish = { navController.popBackStack("main", inclusive = false) }
                            )
                        }
                    }
                }
            }
        }
    }
}