package ru.mealplan.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ru.mealplan.PlannerViewModel

@Composable
internal fun AccountScreen(planner: PlannerViewModel) {
    val profile by planner.account
    val error by planner.error
    val busy by planner.busy
    val signedIn = profile != null
    var registering by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var login by remember(profile?.id) { mutableStateOf(profile?.login.orEmpty()) }
    var name by remember(profile?.id) { mutableStateOf(profile?.displayName.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }

    BackHandler(enabled = signedIn && !busy) { planner.setAccountOpen(false) }
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(when {
                signedIn -> "Аккаунт"
                registering -> "Регистрация"
                else -> "Вход"
            }, style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(login, { login = it }, Modifier.fillMaxWidth(), enabled = !busy,
                singleLine = true, label = { Text("Логин") })
            if (signedIn || registering) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text("Имя") })
            }
            PasswordField(password, { password = it }, if (signedIn) "Текущий пароль" else "Пароль", !busy)
            if (signedIn) PasswordField(newPassword, { newPassword = it }, "Новый пароль", !busy)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = {
                    if (signedIn) planner.updateAccount(login, name, password, newPassword.ifEmpty { null })
                    else planner.signIn(login, password, name.takeIf { registering })
                },
                enabled = !busy && login.isNotBlank() && password.isNotEmpty() &&
                    (!(signedIn || registering) || name.isNotBlank())
            ) {
                Text(when {
                    signedIn -> "Сохранить"
                    registering -> "Зарегистрироваться"
                    else -> "Войти"
                })
            }
            if (signedIn) {
                TextButton(onClick = { planner.setAccountOpen(false) }, enabled = !busy) { Text("К меню") }
                TextButton(onClick = planner::signOut, enabled = !busy) { Text("Выйти") }
                TextButton(onClick = { deleting = true }, enabled = !busy && password.isNotEmpty()) {
                    Text("Удалить аккаунт", color = MaterialTheme.colorScheme.error)
                }
            } else {
                TextButton(onClick = { registering = !registering }, enabled = !busy) {
                    Text(if (registering) "Уже есть аккаунт" else "Создать аккаунт")
                }
            }
        }
    }
    if (deleting && signedIn) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Удалить аккаунт?") },
            text = { Text("Аккаунт и сохранённые на этом устройстве меню и запасы будут удалены.") },
            confirmButton = {
                TextButton(onClick = { deleting = false; planner.deleteAccount(password) }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun PasswordField(value: String, change: (String) -> Unit, label: String, enabled: Boolean) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) }, visualTransformation = PasswordVisualTransformation())
}
