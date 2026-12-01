package ru.ritg.assessmentritg

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.ui.MainScreen
import ru.ritg.assessmentritg.ui.admin.AdminPanelScreen
import ru.ritg.assessmentritg.ui.auth.LoginScreen
import ru.ritg.assessmentritg.ui.auth.RegisterScreen
import ru.ritg.assessmentritg.ui.disciplines.DisciplineDetailScreen
import ru.ritg.assessmentritg.ui.exam.ExamScreen
import ru.ritg.assessmentritg.ui.theme.AssessmentAppRitgTheme
import ru.ritg.assessmentritg.ui.viewmodels.MainViewModel
import ru.ritg.assessmentritg.ui.viewmodels.UiState
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AssessmentAppRitgTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val navController = rememberNavController()
                    val coroutineScope = rememberCoroutineScope()
                    val mainViewModel: MainViewModel = hiltViewModel()

                    var startDestination by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(Unit) {
                        val isLoggedIn = sessionManager.isLoggedIn.first()
                        // Проверяем, что пользователь из сессии реально существует в БД
                        val user = if (isLoggedIn) mainViewModel.restoreSession() else null
                        startDestination = when {
                            user == null -> "login"
                            user.role == "ADMIN" || user.role == "TEACHER" -> "admin_panel"
                            else -> "main"
                        }
                    }

                    if (startDestination == null) return@Surface

                    val logoutAndRestart: () -> Unit = {
                        coroutineScope.launch {
                            mainViewModel.logout()
                            this@MainActivity.restartApp()
                        }
                    }

                    NavHost(navController = navController, startDestination = startDestination!!) {

                        composable("login") {
                            val loginState by mainViewModel.loginState.collectAsState()

                            LoginScreen(
                                onNavigateToRegister = { navController.navigate("register") },
                                onLoginClick = { email, pass ->
                                    mainViewModel.login(email, pass)
                                },
                                errorMessage = (loginState as? UiState.Error)?.message
                            )

                            LaunchedEffect(loginState) {
                                if (loginState is UiState.Success) {
                                    val user = mainViewModel.currentUser.value
                                    val destination = if (user?.role == "ADMIN" || user?.role == "TEACHER") {
                                        "admin_panel"
                                    } else {
                                        "main"
                                    }
                                    navController.navigate(destination) {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable("register") {
                            val regState by mainViewModel.registerState.collectAsState()

                            RegisterScreen(
                                onNavigateToLogin = { navController.popBackStack() },
                                onRegisterClick = { name, dir, email, pass ->
                                    mainViewModel.register(name, dir, email, pass)
                                },
                                errorMessage = (regState as? UiState.Error)?.message
                            )

                            LaunchedEffect(regState) {
                                if (regState is UiState.Success) {
                                    navController.navigate("main") {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable("main") {
                            MainScreen(
                                onDisciplineClick = { id -> navController.navigate("discipline_detail/$id") },
                                onLogout = logoutAndRestart
                            )
                        }

                        composable("admin_panel") {
                            AdminPanelScreen(
                                onLogout = logoutAndRestart
                            )
                        }

                        composable("discipline_detail/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            DisciplineDetailScreen(
                                disciplineId = id,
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

    private fun restartApp() {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            intent.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
            )
            startActivity(intent)
        }
        finish()
    }
}
