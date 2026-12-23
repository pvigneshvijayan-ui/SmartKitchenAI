package com.smartkitchen.ai.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import com.smartkitchen.ai.AppViewModel
import com.smartkitchen.ai.core.*
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KitchenScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var editing by remember { mutableStateOf<Ingredient?>(null) }
    var photoUri by rememberSaveable { mutableStateOf("") }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.quickAdd(it) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.recognize(it) } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) vm.recognize(Uri.parse(photoUri)) }

    fun tryLaunch(block: () -> Unit) {
        try {
            block()
        } catch (e: ActivityNotFoundException) {
            vm.message = "No app on this phone can do that."
        }
    }

    val today = LocalDate.now()
    val shown = vm.data.inventory.filter { filter == "All" || it.category == filter }

    Page {
        item { Title("My Kitchen") }
        item {
            SoftCard {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Quick add: 2 tomatoes, 200 g chicken, rice") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.quickAdd(text); text = "" }, enabled = text.isNotBlank()) { Text("Add") }
                    FilledTonalIconButton(onClick = {
                        tryLaunch {
                            voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your ingredients"))
                        }
                    }) { Icon(Icons.Outlined.Mic, "Voice input") }
                    FilledTonalIconButton(onClick = {
                        tryLaunch {
                            val file = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("shot.jpg")
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                            photoUri = uri.toString()
                            camera.launch(uri)
                        }
                    }) { Icon(Icons.Outlined.PhotoCamera, "Take a photo") }
                    FilledTonalIconButton(onClick = {
                        tryLaunch { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    }) { Icon(Icons.Outlined.Image, "Upload a photo") }
                }
            }
        }
        item {
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Search ingredient database") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true)
            if (search.isNotBlank()) {
                IngredientDb.search(search).take(6).forEach { known ->
                    TextButton(onClick = {
                        editing = vm.ingredient(known.name, if (known.unit == "piece") 1.0 else 200.0, known.unit)
                        search = ""
                    }) { Text("${known.name} · ${known.category}") }
                }
                TextButton(onClick = { editing = vm.ingredient(search.trim(), 1.0, "piece"); search = "" }) { Text("Add “${search.trim()}” manually") }
            }
        }
        item { Chips(listOf("All") + CATEGORIES, listOf(filter)) { filter = it } }
        if (shown.isEmpty()) item { Text("No ingredients here yet.") }
        CATEGORIES.forEach { category ->
            val group = shown.filter { it.category == category }
            if (group.isNotEmpty()) {
                item { Section(category) }
                group.forEach { stock ->
                    item(key = stock.id) {
                        SoftCard(onClick = { editing = stock }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stock.name, style = MaterialTheme.typography.titleMedium)
                                    val amount = if (stock.quantity > 0) "${Units.format(stock.quantity)} ${stock.unit}" else "amount not set"
                                    Text("$amount · ${stock.state}", style = MaterialTheme.typography.bodySmall)
                                    Kitchen.daysLeft(stock, today)?.let { days ->
                                        Text(when { days < 0 -> "Expired"; days == 0L -> "Expires today"; else -> "Expires in $days days" },
                                            color = if (days <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                IconButton(onClick = { vm.remove(stock) }) { Icon(Icons.Outlined.Delete, "Remove ${stock.name}") }
                            }
                        }
                    }
                }
            }
        }
        item {
            Button(onClick = { vm.generate { nav.tab("recipes") } }, Modifier.fillMaxWidth().height(56.dp)) { Text("GENERATE HEALTHY RECIPES") }
        }
    }

    editing?.let { original -> IngredientEditor(original, onDismiss = { editing = null }) { vm.upsert(it); editing = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IngredientEditor(original: Ingredient, onDismiss: () -> Unit, onSave: (Ingredient) -> Unit) {
    var item by remember { mutableStateOf(original) }
    var quantity by remember { mutableStateOf(Units.format(original.quantity)) }
    var pickDate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = item.name.isNotBlank(), onClick = { onSave(item.copy(quantity = quantity.replace(',', '.').toDoubleOrNull() ?: 0.0)) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Ingredient") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(item.name, { item = item.copy(name = it) }, label = { Text("Name") })
                OutlinedTextField(quantity, { quantity = it }, label = { Text("Quantity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Dropdown("Unit", item.unit, UNITS) { item = item.copy(unit = it) }
                Dropdown("Category", item.category, CATEGORIES) { item = item.copy(category = it) }
                Chips(STATES, listOf(item.state)) { item = item.copy(state = it) }
                OutlinedButton(onClick = { pickDate = true }, Modifier.fillMaxWidth()) { Text("Expiry: ${item.expiry.ifEmpty { "not set" }}") }
                if (item.expiry.isNotEmpty()) TextButton(onClick = { item = item.copy(expiry = "") }) { Text("Clear expiry date") }
            }
        },
    )
    if (pickDate) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { item = item.copy(expiry = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                    pickDate = false
                }) { Text("OK") }
            },
        ) { DatePicker(state) }
    }
}

/** Photo, voice and text results are always reviewed before they enter the kitchen. */
@Composable
fun ConfirmIngredients(vm: AppViewModel) {
    var rows by remember(vm.pending) { mutableStateOf(vm.pending.map { it to Units.format(it.quantity) }) }
    AlertDialog(
        onDismissRequest = { vm.pending = emptyList() },
        title = { Text("Check your ingredients") },
        confirmButton = {
            TextButton(onClick = {
                vm.confirmPending(rows.filter { it.first.name.isNotBlank() }.map { (i, q) -> i.copy(quantity = q.replace(',', '.').toDoubleOrNull() ?: 0.0) })
            }) { Text("Add ${rows.size}") }
        },
        dismissButton = { TextButton(onClick = { vm.pending = emptyList() }) { Text("Cancel") } },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.first.id }) { row ->
                    val (item, quantity) = row
                    fun change(i: Ingredient, q: String) { rows = rows.map { if (it.first.id == item.id) i to q else it } }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(item.name, { change(item.copy(name = it), quantity) }, Modifier.weight(1f), singleLine = true)
                            IconButton(onClick = { rows = rows.filterNot { it.first.id == item.id } }) { Icon(Icons.Outlined.Close, "Remove") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(quantity, { change(item, it) }, Modifier.width(100.dp), label = { Text("Qty") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            Box(Modifier.weight(1f)) { Dropdown("Unit", item.unit, UNITS) { change(item.copy(unit = it), quantity) } }
                        }
                    }
                }
            }
        },
    )
}
