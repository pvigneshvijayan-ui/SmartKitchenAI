package com.smartkitchen.ai.ui

import android.Manifest
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Locale

@Composable
private fun rememberSpeaker(): (String) -> Unit {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(context.applicationContext) { ready = it == TextToSpeech.SUCCESS } }
    DisposableEffect(Unit) { onDispose { tts.stop(); tts.shutdown() } }
    return { text ->
        if (ready) {
            tts.setLanguage(Locale.US)
            if (text.isEmpty()) tts.stop() else tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "step")
        }
    }
}

private fun spoken(index: Int, step: Step) = buildString {
    append("Step ${index + 1}. ${step.text}")
    if (step.temperatureC > 0) append(" Temperature ${step.temperatureC} degrees Celsius.")
    if (step.minutes > 0) append(" About ${step.minutes} minutes.")
}

@Composable
fun RecipeScreen(vm: AppViewModel, nav: NavHostController, id: String) {
    val recipe = vm.recipe(id)
    if (recipe == null) {
        Page { item { Text("This recipe was removed.") } }
        return
    }
    val speak = rememberSpeaker()
    var reading by remember { mutableIntStateOf(-1) }
    var change by remember { mutableStateOf("") }
    var perServing by remember { mutableStateOf(true) }
    var notes by remember(id) { mutableStateOf(recipe.notes) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val a = Kitchen.availability(recipe, vm.data.inventory, LocalDate.now())

    // The screen stays on while a recipe is open.
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }

    Page {
        item { FoodImage(vm, recipe, Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.large)) }
        item {
            Title(recipe.title)
            if (recipe.description.isNotBlank()) Text(recipe.description)
            Text("Prep ${recipe.prepMinutes} min · Cook ${recipe.cookMinutes} min · ${recipe.difficulty} · Serves ${recipe.servings}", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.edit(id) { it.copy(favorite = !it.favorite) } }) {
                    Icon(if (recipe.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, "Favourite", tint = MaterialTheme.colorScheme.secondary)
                }
                (1..5).forEach { star ->
                    IconButton(onClick = { vm.edit(id) { it.copy(rating = star) } }, Modifier.size(36.dp)) {
                        Icon(if (star <= recipe.rating) Icons.Outlined.Star else Icons.Outlined.StarOutline, "Rate $star", tint = MaterialTheme.colorScheme.secondary)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { vm.delete(id); nav.popBackStack() }) { Icon(Icons.Outlined.Delete, "Delete recipe") }
            }
        }

        item { Section("Ingredients") }
        item {
            SoftCard {
                recipe.ingredients.forEach { ing ->
                    val have = a.missing.none { it.name == ing.name }
                    Row {
                        Text(if (have) "✓ " else "+ ", color = if (have) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                        Column(Modifier.weight(1f)) {
                            Text(ing.name + if (ing.optional) " (optional)" else "")
                            if (ing.substitute.isNotBlank()) Text("Swap: ${ing.substitute}", style = MaterialTheme.typography.bodySmall)
                        }
                        val amount = if (ing.quantity > 0) "${Units.format(ing.quantity)} ${ing.unit}" else "to taste"
                        Text(amount + if (ing.grams > 0 && ing.unit != "g") " (${Math.round(ing.grams)} g)" else "")
                    }
                }
                if (a.missing.isNotEmpty()) Button(onClick = { vm.addMissing(recipe) }) { Text("Add missing to shopping list") }
            }
        }

        item { Section("Cooking instructions") }
        if (vm.timers.isNotEmpty()) item {
            SoftCard {
                vm.timers.forEach { t ->
                    val left = ((t.endsAt - now) / 1000).coerceAtLeast(0)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.label, Modifier.weight(1f))
                        Text(if (left == 0L) "Done!" else "%d:%02d".format(left / 60, left % 60), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { vm.stopTimer(t) }) { Text(if (left == 0L) "Clear" else "Stop") }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = recipe.steps.isNotEmpty(), onClick = {
                    reading = (reading + 1) % recipe.steps.size
                    speak(spoken(reading, recipe.steps[reading]))
                }) { Icon(Icons.Outlined.VolumeUp, null); Text(if (reading < 0) "  Read aloud" else "  Next step") }
                if (reading >= 0) {
                    OutlinedButton(onClick = { speak(spoken(reading, recipe.steps[reading])) }) { Text("Repeat") }
                    OutlinedButton(onClick = { speak(""); reading = -1 }) { Text("Stop") }
                }
            }
        }
        recipe.steps.forEachIndexed { i, step ->
            item {
                SoftCard {
                    Text("Step ${i + 1}" + if (i == reading) "  · reading" else "", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(step.text)
                    val facts = listOfNotNull(
                        step.temperatureC.takeIf { it > 0 }?.let { "$it °C" },
                        step.minutes.takeIf { it > 0 }?.let { "about $it min" },
                    )
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.labelLarge)
                    if (step.illustrate) FoodImage(vm, recipe, Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(MaterialTheme.shapes.medium), stepIndex = i)
                    if (step.timerSeconds > 0) {
                        OutlinedButton(onClick = {
                            if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                            vm.startTimer("${recipe.title}: step ${i + 1}", step.timerSeconds)
                        }) { Text("Start %d:%02d timer".format(step.timerSeconds / 60, step.timerSeconds % 60)) }
                    }
                }
            }
        }

        item { Section("Nutrition (estimated)") }
        item {
            SoftCard {
                val n = recipe.nutrition
                if (n == null) {
                    Text("Not calculated yet.")
                    Button(onClick = { vm.calculateNutrition(id) }) { Text("Calculate") }
                } else {
                    Chips(listOf("Per serving", "Whole recipe"), listOf(if (perServing) "Per serving" else "Whole recipe")) { perServing = it == "Per serving" }
                    val v = if (perServing) n.perServing else n.total
                    MacroChart(v)
                    listOf(
                        Triple("Calories", v.calories, "kcal"), Triple("Protein", v.proteinG, "g"), Triple("Carbohydrates", v.carbsG, "g"),
                        Triple("Total fat", v.fatG, "g"), Triple("Saturated fat", v.saturatedFatG, "g"), Triple("Dietary fibre", v.fibreG, "g"),
                        Triple("Sugar", v.sugarG, "g"), Triple("Sodium", v.sodiumMg, "mg"), Triple("Cholesterol", v.cholesterolMg, "mg"),
                    ).forEach { (label, value, unit) ->
                        Row { Text(label, Modifier.weight(1f)); Text(if (value == null) "not available" else "${num(value)} $unit") }
                    }
                    val serving = n.perServing
                    Progress("Daily calories, 1 serving", serving.calories ?: 0.0, vm.data.preferences.calorieTarget, "kcal")
                    Progress("Daily protein, 1 serving", serving.proteinG ?: 0.0, vm.data.preferences.proteinTarget, "g")
                    Text("Estimate from ${n.source} using raw ingredient weights (${Math.round(n.coverage * 100)}% of weight matched). " +
                        "Cooking changes the real values. This is not medical advice.", style = MaterialTheme.typography.bodySmall)
                    if (n.unmatched.isNotEmpty()) Text("Not counted: ${n.unmatched.joinToString()}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (n.incomplete.isNotEmpty()) Text("Some foods lack data, so these may be low: ${n.incomplete.joinToString { it.removeSuffix("Mg").removeSuffix("G") }}", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { vm.logEaten(recipe) }) { Text("I ate this (1 serving)") }
                }
            }
        }

        item { Section("Health guide") }
        item {
            SoftCard {
                Health.suitability(recipe.nutrition).forEach { Text("• $it") }
                (recipe.healthBenefits + recipe.healthTips).forEach { Text("• $it") }
                if (recipe.highProteinSwap.isNotBlank()) Text("Higher protein: ${recipe.highProteinSwap}")
                if (recipe.lowCalorieSwap.isNotBlank()) Text("Lower calorie: ${recipe.lowCalorieSwap}")
                recipe.heartTips.forEach { Text("Heart-healthy: $it") }
            }
        }

        item { Section("Adjust with AI") }
        item {
            SoftCard {
                OutlinedTextField(change, { change = it }, Modifier.fillMaxWidth(), label = { Text("e.g. less oil, no dairy, for 4 people") })
                Button(enabled = change.isNotBlank(), onClick = { vm.customize(recipe, change) { nav.navigate("recipe/$it") }; change = "" }) { Text("Create new version") }
            }
        }
        item {
            SoftCard {
                OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), minLines = 3, label = { Text("My cooking notes") })
                TextButton(enabled = notes != recipe.notes, onClick = { vm.edit(id) { it.copy(notes = notes) } }) { Text("Save notes") }
            }
        }
    }
}
