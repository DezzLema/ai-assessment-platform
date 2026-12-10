package ru.ritg.assessmentritg.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

/**
 * Выполняет [action] при каждом возврате экрана в foreground (RESUMED), в том числе
 * при первом показе. Нужен, чтобы данные, изменённые в веб-админке или на другом клиенте,
 * подтягивались при возврате в приложение, а не только при холодном старте.
 */
@Composable
fun OnResume(action: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            action()
        }
    }
}
