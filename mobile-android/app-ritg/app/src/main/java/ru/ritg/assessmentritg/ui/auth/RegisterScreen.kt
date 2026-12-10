package ru.ritg.assessmentritg.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.ritg.assessmentritg.data.model.Directions
import ru.ritg.assessmentritg.ui.components.BrandAuthHeader
import ru.ritg.assessmentritg.ui.components.BrandFieldLabel
import ru.ritg.assessmentritg.ui.components.BrandPrimaryButton
import ru.ritg.assessmentritg.ui.components.BrandSegmentedControl
import ru.ritg.assessmentritg.ui.components.Overline
import ru.ritg.assessmentritg.ui.components.brandFieldColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(
    onNavigateToLogin: () -> Unit,
    onRegisterClick: (String, String, String, String) -> Unit,
    onVerifyCode: (String) -> Unit,
    onCancelCode: () -> Unit,
    codeRequested: Boolean = false,
    debugCode: String? = null,
    errorMessage: String? = null,
    directionOptions: List<String> = Directions.list
) {
    // Названия направлений приходят с сервера; пока кэш пуст — локальный список.
    val options = if (directionOptions.isEmpty()) Directions.list else directionOptions

    var fullName by remember { mutableStateOf("") }
    var direction by remember {
        mutableStateOf(options.firstOrNull() ?: Directions.default)
    }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var directionExpanded by remember { mutableStateOf(false) }
    var verificationCode by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        BrandAuthHeader()

        Spacer(Modifier.height(28.dp))

        BrandSegmentedControl(
            options = listOf("Вход", "Регистрация"),
            selectedIndex = 1,
            onSelect = { index -> if (index == 0) onNavigateToLogin() }
        )

        Spacer(Modifier.height(24.dp))

        BrandFieldLabel("ФИО")
        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it },
            placeholder = { Text("Иванов Иван Иванович") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors()
        )

        Spacer(Modifier.height(16.dp))

        BrandFieldLabel("Отдел / Специализация")
        ExposedDropdownMenuBox(
            expanded = directionExpanded,
            onExpandedChange = { directionExpanded = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = direction,
                onValueChange = {},
                readOnly = true,
                placeholder = { Text("Выберите направление") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = directionExpanded)
                },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = brandFieldColors()
            )
            ExposedDropdownMenu(
                expanded = directionExpanded,
                onDismissRequest = { directionExpanded = false }
            ) {
                options.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            direction = item
                            directionExpanded = false
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        BrandFieldLabel("Электронная почта")
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            placeholder = { Text("employee@ritg.ru") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )

        Spacer(Modifier.height(16.dp))

        BrandFieldLabel("Пароль")
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            placeholder = { Text("Не короче 8 символов") },
            supportingText = { Text("Пароль общий с веб-версией портала") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = brandFieldColors(),
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) {
                            Icons.Outlined.VisibilityOff
                        } else {
                            Icons.Outlined.Visibility
                        },
                        contentDescription = if (passwordVisible) {
                            "Скрыть пароль"
                        } else {
                            "Показать пароль"
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )

        Spacer(Modifier.height(18.dp))

        Surface(
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Overline("Что дальше", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Аттестации и сроки прохождения назначает администратор портала. " +
                        "После назначения они появятся в разделе «Аттестации».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(24.dp))

        if (codeRequested) {
            // Шаг 2: аккаунт создаёт сервер после подтверждения почты —
            // тот же аккаунт, что и в веб-версии.
            BrandFieldLabel("Код подтверждения")
            OutlinedTextField(
                value = verificationCode,
                onValueChange = { value ->
                    verificationCode = value.filter { it.isDigit() }.take(6)
                },
                placeholder = { Text("6 цифр из письма") },
                supportingText = {
                    Text(
                        debugCode?.let { "Код для локальной разработки: $it" }
                            ?: "Код отправлен на указанную почту"
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = brandFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            Spacer(Modifier.height(18.dp))

            BrandPrimaryButton(
                text = "Подтвердить регистрацию",
                onClick = { onVerifyCode(verificationCode) }
            )

            Spacer(Modifier.height(8.dp))

            TextButton(
                onClick = {
                    verificationCode = ""
                    onCancelCode()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Изменить данные",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            BrandPrimaryButton(
                text = "Зарегистрироваться",
                onClick = { onRegisterClick(fullName, direction, email, password) }
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}
