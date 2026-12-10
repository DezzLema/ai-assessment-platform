package ru.ritg.assessmentritg

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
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

    @Inject
    lateinit var mobileSync: MobileSyncRepository

    private var lastForegroundRefresh = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AssessmentAppRitgTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val navController = rememberNavController()
                    val coroutineScope = rememberCoroutineScope()
                    val mainViewModel: MainViewModel = hiltViewModel()

                    var startDestination by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(Unit) {
                        val isLoggedIn = sessionManager.isLoggedIn.first()

                        val user = if (isLoggedIn) mainViewModel.restoreSession() else null
                        startDestination = when {
                            user == null -> "login"
                            user.role == "ADMIN" || user.role == "TEACHER" -> "admin_panel"
                            else -> "main"
                        }

                        // Сессия есть — подтягиваем серверное состояние (изменения из веба).
                        if (user != null) mainViewModel.refresh()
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
                            val codeRequested by mainViewModel.codeRequested.collectAsState()
                            val debugCode by mainViewModel.debugCode.collectAsState()
                            val directionTitles by mainViewModel.directionTitles.collectAsState()

                            RegisterScreen(
                                onNavigateToLogin = {
                                    mainViewModel.cancelRegistration()
                                    navController.popBackStack()
                                },
                                onRegisterClick = { name, dir, email, pass ->
                                    mainViewModel.register(name, dir, email, pass)
                                },
                                onVerifyCode = { code ->
                                    mainViewModel.verifyRegistrationCode(code)
                                },
                                onCancelCode = { mainViewModel.cancelRegistration() },
                                codeRequested = codeRequested,
                                debugCode = debugCode,
                                errorMessage = (regState as? UiState.Error)?.message,
                                directionOptions = directionTitles
                            )

                            LaunchedEffect(regState) {
                                if (regState is UiState.Success) {
                                    mainViewModel.cancelRegistration()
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

    /**
     * Возврат в приложение: подтягиваем данные с сервера, чтобы изменения, сделанные
     * в веб-админке или на другом клиенте, появились без перезапуска. Частые onStart
     * (диалоги, переключение задач) не должны спамить API — троттлинг ниже.
     */
    override fun onStart() {
        super.onStart()

        if (!mobileSync.hasSession()) return

        val now = System.currentTimeMillis()
        if (now - lastForegroundRefresh < FOREGROUND_REFRESH_INTERVAL_MS) return
        lastForegroundRefresh = now

        lifecycleScope.launch { mobileSync.refresh() }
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

    private companion object {
        const val FOREGROUND_REFRESH_INTERVAL_MS = 20_000L
    }
}
