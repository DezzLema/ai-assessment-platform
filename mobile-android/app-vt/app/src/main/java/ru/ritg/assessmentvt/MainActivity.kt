package ru.ritg.assessmentvt

import android.content.Intent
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
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.ui.MainScreen
import ru.ritg.assessmentvt.ui.admin.AdminPanelScreen
import ru.ritg.assessmentvt.ui.auth.LoginScreen
import ru.ritg.assessmentvt.ui.auth.RegisterScreen
import ru.ritg.assessmentvt.ui.disciplines.DisciplineDetailScreen
import ru.ritg.assessmentvt.ui.exam.ExamScreen
import ru.ritg.assessmentvt.ui.theme.AssessmentAppVtTheme
import ru.ritg.assessmentvt.ui.viewmodels.MainViewModel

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
                    val coroutineScope = rememberCoroutineScope()
                    val mainViewModel: MainViewModel = hiltViewModel()

                    var startDestination by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(Unit) {
                        val isLoggedIn = sessionManager.isLoggedIn.first()
                        startDestination = if (isLoggedIn) "main" else "login"
                    }

                    if (startDestination == null) return@Surface

                    NavHost(navController = navController, startDestination = startDestination!!) {

                        composable("login") {
                            LoginScreen(
                                onNavigateToRegister = { navController.navigate("register") },
                                onLoginClick = { email, pass ->
                                    mainViewModel.login(email, pass)
                                }
                            )

                            val loginState by mainViewModel.loginState.collectAsState()
                            LaunchedEffect(loginState) {
                                if (loginState is ru.ritg.assessmentvt.ui.viewmodels.UiState.Success) {
                                    coroutineScope.launch {
                                        sessionManager.saveSession(email = "", name = "")
                                    }
                                    val user = mainViewModel.currentUser.value
                                    if (user?.role == "ADMIN" || user?.role == "TEACHER") {
                                        navController.navigate("admin_panel") {
                                            popUpTo("login") { inclusive = true }
                                        }
                                    } else {
                                        navController.navigate("main") {
                                            popUpTo("login") { inclusive = true }
                                        }
                                    }
                                }
                            }
                        }

                        composable("register") {
                            RegisterScreen(
                                onNavigateToLogin = { navController.popBackStack() },
                                onRegisterClick = { name, dir, email, pass ->
                                    mainViewModel.register(name, dir, email, pass)
                                }
                            )
                            val regState by mainViewModel.registerState.collectAsState()
                            LaunchedEffect(regState) {
                                if (regState is ru.ritg.assessmentvt.ui.viewmodels.UiState.Success) {
                                    navController.navigate("main") {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable("main") {
                            MainScreen(
                                onDisciplineClick = { id -> navController.navigate("discipline_detail/$id") },
                                onLogout = {
                                    coroutineScope.launch {
                                        sessionManager.clearSession()
                                        // ПРИНУДИТЕЛЬНО ПЕРЕЗАПУСКАЕМ АКТИВИТИ
                                        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                                        intent?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                                        context.startActivity(intent)
                                        (context as? android.app.Activity)?.finish()
                                    }
                                }
                            )
                        }

                        composable("admin_panel") {
                            AdminPanelScreen(
                                onLogout = {
                                    coroutineScope.launch {
                                        sessionManager.clearSession()
                                        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                                        intent?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                                        context.startActivity(intent)
                                        (context as? android.app.Activity)?.finish()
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