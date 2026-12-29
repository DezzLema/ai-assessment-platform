package ru.ritg.assessmentritg

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.bootstrap.DatabaseBootstrap
import ru.ritg.assessmentritg.ui.MainScreen
import ru.ritg.assessmentritg.ui.admin.AdminPanelScreen
import ru.ritg.assessmentritg.ui.auth.LoginScreen
import ru.ritg.assessmentritg.ui.auth.RegisterScreen
import ru.ritg.assessmentritg.ui.auth.VerifyEmailScreen
import ru.ritg.assessmentritg.ui.disciplines.DisciplineDetailScreen
import ru.ritg.assessmentritg.ui.disciplines.SubjectTestsScreen
import ru.ritg.assessmentritg.ui.exam.ExamScreen
import ru.ritg.assessmentritg.ui.theme.AssessmentAppRitgTheme
import ru.ritg.assessmentritg.ui.viewmodels.MainViewModel
import ru.ritg.assessmentritg.ui.viewmodels.UiState
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var databaseBootstrap: DatabaseBootstrap

    private val mainViewModel: MainViewModel by viewModels()

    // Задача периодической синхронизации, пока экран виден.
    private var syncJob: Job? = null

    // Запускает обновление с сервера, пока приложение на экране.
    override fun onStart() {
        super.onStart()
        syncJob?.cancel()
        syncJob = lifecycleScope.launch {
            while (isActive) {
                mainViewModel.syncIfSignedIn()
                delay(FOREGROUND_SYNC_INTERVAL_MS)
            }
        }
    }

    // Останавливает синхронизацию, когда экран скрыт.
    override fun onStop() {
        syncJob?.cancel()
        syncJob = null
        super.onStop()
    }

    // Собирает навигацию и ждёт готовности БД перед выбором стартового экрана.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AssessmentAppRitgTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val navController = rememberNavController()
                    val coroutineScope = rememberCoroutineScope()

                    var startDestination by remember { mutableStateOf<String?>(null) }

                    LaunchedEffect(Unit) {
                        // Ждём наполнения БД: направления, шкала, первый администратор, модели.
                        databaseBootstrap.ready.await()
                        val user = mainViewModel.restoreSession()
                        startDestination = when {
                            user == null -> "login"
                            user.role.wire == "admin" || user.role.wire == "teacher" -> "admin_panel"
                            else -> "main"
                        }
                        if (user != null) {
                            mainViewModel.syncFromServer()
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
                            val needsVerification by mainViewModel.loginNeedsVerification.collectAsState()

                            LoginScreen(
                                onNavigateToRegister = {
                                    mainViewModel.loadDirections()
                                    navController.navigate("register")
                                },
                                onLoginClick = { email, pass ->
                                    mainViewModel.login(email, pass)
                                },
                                errorMessage = (loginState as? UiState.Error)?.message,
                                needsVerification = needsVerification,
                                onNavigateToVerify = { navController.navigate("verify") }
                            )

                            LaunchedEffect(loginState) {
                                if (loginState is UiState.Success) {
                                    val user = mainViewModel.currentUser.value
                                    val destination = if (
                                        user?.role?.wire == "admin" || user?.role?.wire == "teacher"
                                    ) {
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
                            val directionsState by mainViewModel.directionsState.collectAsState()
                            val directions = (directionsState as? UiState.Success)?.data.orEmpty()

                            RegisterScreen(
                                directions = directions,
                                onNavigateToLogin = { navController.popBackStack() },
                                onRegisterClick = { name, directionId, email, pass, consent ->
                                    mainViewModel.register(name, directionId, email, pass, consent)
                                }
                            )
                            val regState by mainViewModel.registerState.collectAsState()
                            LaunchedEffect(regState) {
                                if (regState is UiState.Success) {
                                    navController.navigate("verify") {
                                        popUpTo("register") { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable("verify") {
                            val verificationState by mainViewModel.verificationState.collectAsState()
                            val email by mainViewModel.pendingEmail.collectAsState()
                            val demoCode by mainViewModel.demoCode.collectAsState()

                            VerifyEmailScreen(
                                email = email,
                                demoCode = demoCode,
                                state = verificationState,
                                onVerify = mainViewModel::verifyEmail,
                                onResend = mainViewModel::resendCode,
                                onBackToLogin = {
                                    mainViewModel.clearVerificationState()
                                    navController.navigate("login") {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            )

                            LaunchedEffect(verificationState) {
                                if (verificationState is UiState.Success) {
                                    mainViewModel.clearVerificationState()
                                    navController.navigate("login") {
                                        popUpTo("login") { inclusive = true }
                                    }
                                }
                            }
                        }

                        composable("main") {
                            MainScreen(
                                onSubjectClick = { id -> navController.navigate("subject_detail/$id") },
                                onLogout = logoutAndRestart
                            )
                        }

                        composable("admin_panel") {
                            AdminPanelScreen(
                                onLogout = logoutAndRestart
                            )
                        }

                        composable("subject_detail/{id}") { backStackEntry ->
                            val id = backStackEntry.arguments?.getString("id") ?: ""
                            SubjectTestsScreen(
                                subjectId = id,
                                onTestClick = { assessmentId ->
                                    navController.navigate("discipline_detail/$assessmentId")
                                },
                                onBackClick = { navController.popBackStack() }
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

    // Перезапускает приложение с чистым стеком экранов.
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
        /** Как часто подтягивать серверные изменения, пока приложение на экране. */
        const val FOREGROUND_SYNC_INTERVAL_MS = 60_000L
    }
}
