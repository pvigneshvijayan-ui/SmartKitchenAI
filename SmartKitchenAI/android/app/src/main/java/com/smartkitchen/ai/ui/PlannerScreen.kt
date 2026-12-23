package com.smartkitchen.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun PlannerScreen(vm: AppViewModel, nav: NavHostController) {
    val days = (0L..6L).map { LocalDate.now().plusDays(it) }
    val format = DateTimeFormatter.ofPattern("EEE d")
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<String?>(null) }
    val day = days[selected]
    val date = day.toString()
    val meals = vm.data.plan[date].orEmpty()
    val recipes = meals.values.mapNotNull { vm.recipe(it) }
    val totals = Health.sum(recipes.mapNotNull { it.nutrition?.perServing })

    Page {
        item { Title("Weekly Meal Planner") }
        item { Chips(days.map { it.format(format) }, listOf(day.format(format))) { label -> selected = days.indexOfFirst { it.format(format) == label } } }
        item {
            SoftCard {
                Text("Planned for the day (1 serving each)")
                Progress("Calories", totals.calories ?: 0.0, vm.data.preferences.calorieTarget, "kcal")
                Progress("Protein", totals.proteinG ?: 0.0, vm.data.preferences.proteinTarget, "g")
            }
        }
        SLOTS.forEach { slot ->
            item {
                val recipe = meals[slot]?.let { vm.recipe(it) }
                SoftCard(onClick = recipe?.let { { nav.navigate("recipe/${it.id}") } }) {
                    Text(slot, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (recipe != null) FoodImage(vm, recipe, Modifier.size(96.dp))
                        Column(Modifier.weight(1f)) {
                            Text(recipe?.title ?: "Nothing planned", style = MaterialTheme.typography.titleMedium)
                            recipe?.nutrition?.perServing?.let { Text("${num(it.calories)} kcal · ${num(it.proteinG)} g protein") }
                        }
                    }
                    Row {
                        TextButton(onClick = { vm.regenerate(date, slot) }) { Text(if (recipe == null) "Suggest" else "Regenerate") }
                        TextButton(onClick = { picking = slot }) { Text("Replace from my recipes") }
                    }
                }
            }
        }
        item {
            Button(onClick = { vm.generateDays(listOf(date)) }, Modifier.fillMaxWidth()) { Text("Generate this day") }
            OutlinedButton(onClick = { vm.generateDays(days.map { it.toString() }) }, Modifier.fillMaxWidth()) { Text("Generate whole week") }
            TextButton(onClick = {
                days.flatMap { vm.data.plan[it.toString()].orEmpty().values }.mapNotNull { vm.recipe(it) }.forEach { vm.addMissing(it) }
                nav.navigate("shopping")
            }) { Text("Add the week's missing items to shopping list") }
        }
    }

    picking?.let { slot ->
        AlertDialog(
            onDismissRequest = { picking = null },
            confirmButton = { TextButton(onClick = { picking = null }) { Text("Close") } },
            title = { Text("Choose for $slot") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (vm.data.recipes.isEmpty()) Text("No recipes yet.")
                    vm.data.recipes.take(50).forEach { r ->
                        TextButton(onClick = { vm.assign(date, slot, r.id); picking = null }) { Text(r.title) }
                    }
                }
            },
        )
    }
}

@Composable
fun ShoppingScreen(vm: AppViewModel, nav: NavHostController) {
    val items = vm.data.shopping
    Page {
        item { Title("Shopping List") }
        if (items.isEmpty()) item { Text("Your list is empty. Add missing ingredients from a recipe.") }
        items.groupBy { it.category }.forEach { (category, group) ->
            item { Section(category) }
            group.forEach { entry ->
                item(key = entry.id) {
                    SoftCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(entry.purchased, { vm.toggle(entry) })
                            Column(Modifier.weight(1f)) {
                                Text(entry.name)
                                if (entry.quantity > 0) Text("${Units.format(entry.quantity)} ${entry.unit}", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { vm.remove(entry) }) { Icon(Icons.Outlined.Delete, "Remove ${entry.name}") }
                        }
                    }
                }
            }
        }
        if (items.any { it.purchased }) item {
            Button(onClick = { vm.movePurchasedToKitchen() }, Modifier.fillMaxWidth()) { Text("Move purchased items to My Kitchen") }
        }
        item { TextButton(onClick = { nav.popBackStack() }) { Text("Back") } }
    }
}
