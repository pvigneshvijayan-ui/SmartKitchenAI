package com.smartkitchen.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*
import java.time.LocalDate

private const val ONLY_MINE = "Only my ingredients"
private const val FEW_EXTRA = "Needs 1–3 items"
private const val HEALTHY = "Healthy alternatives"
private const val FAVOURITES = "Favourites"
private const val MINE = "My recipes"
private const val HISTORY = "History"

@Composable
fun RecipesScreen(vm: AppViewModel, nav: NavHostController) {
    var tab by rememberSaveable { mutableStateOf(ONLY_MINE) }
    val today = LocalDate.now()
    val data = vm.data
    // The three suggestion tabs show the latest generation (or everything generated, after a restart).
    val latest = data.recipes.filter { it.id in vm.lastBatch }.ifEmpty { data.recipes.filterNot { it.personal } }
    val scored = latest.map { it to Kitchen.availability(it, data.inventory, today) }
    val shown = when (tab) {
        ONLY_MINE -> scored.filter { it.second.onlyMine }
        FEW_EXTRA -> scored.filter { it.second.missing.size in 1..3 }
        HEALTHY -> scored.filter { it.first.isHealthyAlternative }
        FAVOURITES -> data.recipes.filter { it.favorite }.map { it to Kitchen.availability(it, data.inventory, today) }
        MINE -> data.recipes.filter { it.personal }.map { it to Kitchen.availability(it, data.inventory, today) }
        else -> data.recipes.map { it to Kitchen.availability(it, data.inventory, today) }
    }.let { list -> if (tab == HISTORY) list else list.sortedByDescending { Health.score(it.first, it.second, data.preferences) } }

    Page {
        item { Title("AI Recipes") }
        item {
            Button(onClick = { vm.generate { tab = ONLY_MINE } }, Modifier.fillMaxWidth().height(56.dp)) { Text("GENERATE HEALTHY RECIPES") }
        }
        item { Chips(listOf(ONLY_MINE, FEW_EXTRA, HEALTHY, FAVOURITES, MINE, HISTORY), listOf(tab)) { tab = it } }
        if (tab == MINE) item { OutlinedButton(onClick = { nav.navigate("newRecipe") }, Modifier.fillMaxWidth()) { Text("Add my own recipe") } }
        if (shown.isEmpty()) item {
            Text(if (data.recipes.isEmpty()) "Add ingredients, then generate recipes." else "Nothing in this group yet. Try another tab or generate again.")
        }
        shown.forEach { (recipe, _) -> item(key = recipe.id) { RecipeCard(vm, recipe) { nav.navigate("recipe/${recipe.id}") } } }
    }
}

@Composable
fun NewRecipeScreen(vm: AppViewModel, nav: NavHostController) {
    var title by rememberSaveable { mutableStateOf("") }
    var servings by rememberSaveable { mutableStateOf("2") }
    var ingredients by rememberSaveable { mutableStateOf("") }
    var steps by rememberSaveable { mutableStateOf("") }
    Page {
        item { Title("My own recipe") }
        item { OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Recipe name") }) }
        item {
            OutlinedTextField(servings, { servings = it }, Modifier.fillMaxWidth(), label = { Text("Servings") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        item { OutlinedTextField(ingredients, { ingredients = it }, Modifier.fillMaxWidth(), minLines = 5, label = { Text("Ingredients, one per line (200 g chicken)") }) }
        item { OutlinedTextField(steps, { steps = it }, Modifier.fillMaxWidth(), minLines = 5, label = { Text("Steps, one per line") }) }
        item {
            Button(
                enabled = title.isNotBlank() && ingredients.isNotBlank(),
                onClick = { vm.savePersonal(title, servings.toIntOrNull() ?: 2, ingredients, steps) { nav.popBackStack() } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save recipe") }
        }
    }
}
