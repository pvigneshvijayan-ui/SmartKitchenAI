package com.smartkitchen.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
}

private fun List<String>.toggle(x: String) = if (x in this) this - x else this + x

@Composable
fun ProfileScreen(vm: AppViewModel) {
    var name by remember(vm.data.name) { mutableStateOf(vm.data.name) }
    var prefs by remember(vm.data.preferences) { mutableStateOf(vm.data.preferences) }
    var allergies by remember(vm.data.preferences) { mutableStateOf(vm.data.preferences.allergies.joinToString()) }
    var targets by remember(vm.data.preferences) {
        mutableStateOf(with(vm.data.preferences) { listOf(calorieTarget, proteinTarget, carbTarget, fatTarget, servings).map { it.toString() } })
    }
    var server by remember(vm.settings) { mutableStateOf(vm.settings) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val labels = listOf("Daily calories (kcal)", "Daily protein (g)", "Daily carbs (g)", "Daily fat (g)", "Usual servings")

    Page {
        item { Title("Profile") }
        item {
            SoftCard {
                Text("Account", style = MaterialTheme.typography.titleMedium)
                when {
                    !vm.cloudEnabled -> Text("This build has no Firebase settings, so your data stays on this phone. See the README to enable accounts and sync.")
                    vm.email != null -> {
                        Text("Signed in as ${vm.email}")
                        OutlinedButton(onClick = { vm.signOut() }) { Text("Sign out (clears this phone)") }
                    }
                    else -> {
                        Field("Email", email, KeyboardType.Email) { email = it }
                        Field("Password (6+ characters)", password, KeyboardType.Password, secret = true) { password = it }
                        val ready = email.contains('@') && password.length >= 6
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = ready, onClick = { vm.signIn(email, password, false) }) { Text("Sign in") }
                            OutlinedButton(enabled = ready, onClick = { vm.signIn(email, password, true) }) { Text("Create account") }
                        }
                        TextButton(enabled = email.contains('@'), onClick = { vm.resetPassword(email) }) { Text("Forgot password?") }
                    }
                }
                Field("Your name", name) { name = it }
                TextButton(enabled = name != vm.data.name, onClick = { vm.saveName(name.trim()) }) { Text("Save name") }
            }
        }
        item {
            SoftCard {
                Text("Food preferences", style = MaterialTheme.typography.titleMedium)
                Text("Goals")
                Chips(GOALS, prefs.goals) { prefs = prefs.copy(goals = prefs.goals.toggle(it)) }
                Text("Diet")
                Chips(DIETS, prefs.diet) { prefs = prefs.copy(diet = prefs.diet.toggle(it)) }
                Field("Allergies (comma separated)", allergies) { allergies = it }
                labels.forEachIndexed { i, label ->
                    Field(label, targets[i], KeyboardType.Number) { v -> targets = targets.toMutableList().also { it[i] = v.filter(Char::isDigit).take(5) } }
                }
                Button(onClick = {
                    val v = targets.map { it.toIntOrNull() }
                    vm.savePreferences(prefs.copy(
                        allergies = allergies.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                        calorieTarget = v[0] ?: 2000, proteinTarget = v[1] ?: 75, carbTarget = v[2] ?: 250, fatTarget = v[3] ?: 70,
                        servings = (v[4] ?: 2).coerceIn(1, 12),
                    ))
                    vm.message = "Preferences saved."
                }) { Text("Save preferences") }
                Text("Always check labels yourself if you have a serious allergy. Ask a doctor or dietitian for personal targets.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SoftCard {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Chips(listOf("System", "Light", "Dark"), listOf(vm.settings.darkMode)) { vm.saveSettings(vm.settings.copy(darkMode = it)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Create dish photos automatically (each one costs API credit)", Modifier.weight(1f))
                    Switch(vm.settings.autoPhotos, { vm.saveSettings(vm.settings.copy(autoPhotos = it)) })
                }
            }
        }
        item {
            SoftCard {
                Text("Server", style = MaterialTheme.typography.titleMedium)
                Field("Server address (https://…)", server.serverUrl, KeyboardType.Uri) { server = server.copy(serverUrl = it) }
                Field("App token", server.appToken, secret = true) { server = server.copy(appToken = it) }
                Button(onClick = { vm.saveSettings(server); vm.message = "Server settings saved." }) { Text("Save") }
            }
        }
    }
}
