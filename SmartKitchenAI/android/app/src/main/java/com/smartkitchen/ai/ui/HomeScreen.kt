package com.smartkitchen.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*
import java.time.LocalDate

@Composable
fun HomeScreen(vm: AppViewModel, nav: NavHostController) {
    val data = vm.data
    val prefs = data.preferences
    val today = LocalDate.now()
    val eaten = data.eaten.filter { it.date == today.toString() }
    val total = Health.sum(eaten.map { it.nutrients })
    val meals = data.plan[today.toString()].orEmpty()
    val expiring = data.inventory.filter { (Kitchen.daysLeft(it, today) ?: 99) in 0..3 }
    val recommended = data.recipes.sortedByDescending { Health.score(it, Kitchen.availability(it, data.inventory, today), prefs) }.take(3)

    Page {
        item {
            Title(if (data.name.isBlank()) "Welcome to your kitchen" else "Hello, ${data.name}")
            Text("Let's cook something healthy today.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            SoftCard {
                Text("Today's nutrition (estimated)", style = MaterialTheme.typography.titleMedium)
                Progress("Calories", total.calories ?: 0.0, prefs.calorieTarget, "kcal")
                Progress("Protein", total.proteinG ?: 0.0, prefs.proteinTarget, "g")
                Progress("Carbs", total.carbsG ?: 0.0, prefs.carbTarget, "g")
                Progress("Fat", total.fatG ?: 0.0, prefs.fatTarget, "g")
                eaten.forEach { entry ->
                    Row {
                        Text(entry.title, Modifier.weight(1f).padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { vm.undoEaten(entry) }) { Text("Undo") }
                    }
                }
                if (eaten.isEmpty()) Text("Open a recipe and tap “I ate this” to track it.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Button(onClick = { vm.generate { nav.tab("recipes") } }, Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null); Text("  Generate Recipes")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { nav.tab("kitchen") }, Modifier.weight(1f)) { Text("Quick Add Ingredients") }
                OutlinedButton(onClick = { nav.navigate("shopping") }, Modifier.weight(1f)) {
                    Text("Shopping (${data.shopping.count { !it.purchased }})")
                }
            }
        }
        item { Section("What's in My Kitchen") }
        item {
            SoftCard(onClick = { nav.tab("kitchen") }) {
                Text(data.inventory.joinToString(limit = 12) { it.name }.ifEmpty { "Nothing yet. Tap to add ingredients." })
                if (expiring.isNotEmpty()) Text("Use soon: ${expiring.joinToString { it.name }}", color = MaterialTheme.colorScheme.secondary)
            }
        }
        item { Section("Today's meals") }
        item {
            SoftCard {
                SLOTS.forEach { slot ->
                    val recipe = meals[slot]?.let { vm.recipe(it) }
                    TextButton(onClick = { if (recipe != null) nav.navigate("recipe/${recipe.id}") else nav.tab("planner") }) {
                        Text("$slot: ${recipe?.title ?: "plan a meal"}")
                    }
                }
            }
        }
        if (recommended.isNotEmpty()) item { Section("Recommended for you") }
        recommended.forEach { r -> item(key = r.id) { RecipeCard(vm, r) { nav.navigate("recipe/${r.id}") } } }
    }
}
