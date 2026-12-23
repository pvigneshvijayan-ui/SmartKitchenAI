package com.smartkitchen.ai.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun Page(content: LazyListScope.() -> Unit) {
    // Capped width keeps lines readable on tablets and landscape.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 640.dp).fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

@Composable
fun Section(text: String) = Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)

@Composable
fun SoftCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(1.dp),
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }
}

@Composable
fun Chips(options: List<String>, selected: List<String>, onClick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(selected = it in selected, onClick = { onClick(it) }, label = { Text(it) }) }
    }
}

@Composable
fun FoodImage(vm: AppViewModel, recipe: Recipe, modifier: Modifier = Modifier, stepIndex: Int? = null) {
    val key = if (stepIndex == null) recipe.id else "${recipe.id}_step$stepIndex"
    val version = vm.imageVersions[key]
    val bitmap by produceState<ImageBitmap?>(null, key, version) {
        value = withContext(Dispatchers.IO) {
            val file = vm.imageFile(key)
            if (file.exists()) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null
        }
    }
    // Step pictures are only made when asked for; dish pictures load when first shown.
    LaunchedEffect(key, vm.settings.autoPhotos) { if (stepIndex == null) vm.ensureImage(recipe) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val image = bitmap
        val error = vm.imageErrors[key]
        if (image != null) {
            Image(image, "AI-generated picture of ${recipe.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Text("AI image", Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.small).padding(horizontal = 6.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                Icon(Icons.Outlined.Restaurant, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                if (error != null || !vm.settings.autoPhotos || stepIndex != null) {
                    TextButton(onClick = { vm.ensureImage(recipe, stepIndex, force = true) }) { Text(if (error != null) "Retry photo" else "Create photo") }
                } else {
                    Text("Creating photo…", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun RecipeCard(vm: AppViewModel, recipe: Recipe, onClick: () -> Unit) {
    val a = Kitchen.availability(recipe, vm.data.inventory, LocalDate.now())
    Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), elevation = CardDefaults.cardElevation(2.dp)) {
        FoodImage(vm, recipe, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(recipe.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (recipe.favorite) Icon(Icons.Outlined.Favorite, "Favourite", tint = MaterialTheme.colorScheme.secondary)
            }
            if (recipe.description.isNotBlank()) Text(recipe.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Prep ${recipe.prepMinutes} min · Cook ${recipe.cookMinutes} min · ${recipe.difficulty} · Serves ${recipe.servings}", style = MaterialTheme.typography.labelLarge)
            recipe.nutrition?.perServing?.let {
                Text("≈ ${num(it.calories)} kcal · ${num(it.proteinG)} g protein per serving", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Text("Have: ${a.available.joinToString { it.name }.ifEmpty { "none yet" }}", style = MaterialTheme.typography.bodySmall)
            Text(if (a.missing.isEmpty()) "You have everything" else "Missing: ${a.missing.joinToString { it.name }}",
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                color = if (a.missing.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
            recipe.healthTips.firstOrNull()?.let { Text("Tip: $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
}

fun num(v: Double?): String = if (v == null) "—" else Math.round(v).toString()

@Composable
fun Progress(label: String, value: Double, target: Int, unit: String) {
    Column {
        Row {
            Text(label, Modifier.weight(1f))
            Text("${num(value)} / $target $unit", style = MaterialTheme.typography.labelLarge)
        }
        LinearProgressIndicator(progress = { (value / maxOf(1, target)).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.small))
    }
}

/** Share of energy from protein, carbohydrate and fat. */
@Composable
fun MacroChart(n: Nutrients) {
    val parts = listOf(
        Triple("Protein", (n.proteinG ?: 0.0) * 4, MaterialTheme.colorScheme.primary),
        Triple("Carbs", (n.carbsG ?: 0.0) * 4, MaterialTheme.colorScheme.secondary),
        Triple("Fat", (n.fatG ?: 0.0) * 9, MaterialTheme.colorScheme.tertiary),
    )
    val total = parts.sumOf { it.second }
    if (total <= 0) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                var start = -90f
                parts.forEach { (_, kcal, color) ->
                    val sweep = (kcal / total * 360).toFloat()
                    drawArc(color, start, sweep, false, style = Stroke(16.dp.toPx()))
                    start += sweep
                }
            }
            Text("${num(n.calories)}\nkcal", textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            parts.forEach { (label, kcal, color) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(color))
                    Text("  $label ${Math.round(kcal / total * 100)}%")
                }
            }
        }
    }
}

@Composable
fun Dropdown(label: String, value: String, options: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) { Text("$label: $value") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { DropdownMenuItem(text = { Text(it) }, onClick = { onChange(it); open = false }) }
        }
    }
}
