package ru.ritg.assessmentritg.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import ru.ritg.assessmentritg.ui.disciplines.DisciplinesScreen
import ru.ritg.assessmentritg.ui.profile.ProfileScreen // Импорт экрана профиля
import ru.ritg.assessmentritg.ui.theme.PrimaryBlue
import ru.ritg.assessmentritg.ui.theme.TextSecondary

data class BottomNavItem(
    val title: String,
    val icon: ImageVector,
    val route: String
)

// Главный экран с вкладками предметов и профиля.
@Composable
fun MainScreen(
    onSubjectClick: (String) -> Unit,
    onLogout: () -> Unit // <-- Добавлен коллбэк для выхода
) {
    val navController = rememberNavController()
    val items = listOf(
        BottomNavItem("Аттестация", Icons.Default.List, "disciplines"),
        BottomNavItem("Профиль", Icons.Default.Person, "profile")
    )

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStackEntry?.destination

                items.forEach { item ->
                    NavigationBarItem(
                        icon = { Icon(item.icon, contentDescription = item.title) },
                        label = { Text(item.title) },
                        selected = currentDestination?.hierarchy?.any { it.route == item.route } == true,
                        onClick = {
                            navController.navigate(item.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PrimaryBlue,
                            selectedTextColor = PrimaryBlue,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary,
                            indicatorColor = Color.Transparent
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "disciplines",
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("disciplines") {
                DisciplinesScreen(onSubjectClick = onSubjectClick)
            }
            composable("profile") {
                ProfileScreen(
                    onLogoutClick = onLogout // Передаем вызов выхода наверх
                )
            }
        }
    }
}