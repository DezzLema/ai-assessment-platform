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
import ru.ritg.assessmentvt.ui.disciplines.DisciplinesScreen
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
                        composable("login") {
                            LoginScreen(
                                onNavigateToRegister = { /* Пока заглушка */ },
                                onLoginClick = { email, pass ->
                                    // Временная заглушка: сразу переходим на дисциплины
                                    // Позже здесь будет вызов viewModel.login()
                                    navController.navigate("disciplines")
                                }
                            )
                        }
                        composable("disciplines") {
                            DisciplinesScreen(
                                onDisciplineClick = { id ->
                                    // Пока просто выводим в лог, потом сделаем переход на детали
                                    println("Clicked discipline: $id")
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}