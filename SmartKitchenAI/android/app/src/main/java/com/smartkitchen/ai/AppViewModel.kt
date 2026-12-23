package com.smartkitchen.ai

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartkitchen.ai.core.*
import com.smartkitchen.ai.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID

data class CookTimer(val id: Int, val label: String, val endsAt: Long)

fun newId(): String = UUID.randomUUID().toString()

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val cloud = Cloud(app)
    private val api = Api({ settings }, { cloud.idToken() })

    var data by mutableStateOf(store.load()); private set
    var settings by mutableStateOf(store.settings()); private set
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    var email by mutableStateOf(cloud.email); private set
    val cloudEnabled get() = cloud.enabled

    /** Ingredients found in a photo or dictated, waiting for the user to confirm. */
    var pending by mutableStateOf<List<Ingredient>>(emptyList())
    var lastBatch by mutableStateOf<List<String>>(emptyList()); private set
    val timers = mutableStateListOf<CookTimer>()

    /** Bumped when a picture lands on disk so screens reload it. */
    val imageVersions = mutableStateMapOf<String, Int>()
    val imageErrors = mutableStateMapOf<String, String>()
    private val imagesLoading = mutableSetOf<String>()
    private val imageSlots = Semaphore(2)
    private var syncJob: Job? = null
    private var synced = false

    init {
        if (cloud.uid != null) task("Syncing…") { sync() }
    }

    private fun update(change: (AppData) -> AppData) {
        data = change(data).copy(updatedAt = System.currentTimeMillis())
        val snapshot = data
        viewModelScope.launch(Dispatchers.IO) { runCatching { store.save(snapshot) } }
        if (synced) {
            syncJob?.cancel()
            syncJob = viewModelScope.launch {
                delay(1500)
                runCatching { cloud.push(data) }.onFailure { if (it !is CancellationException) message = "Cloud sync failed. Your data is saved on this phone." }
            }
        }
    }

    private fun task(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Something went wrong."
            } finally {
                busy = null
            }
        }
    }

    // Accounts

    private suspend fun sync() {
        val uid = cloud.uid ?: return
        val remote = cloud.pull()
        if (remote != null) {
            val local = data
            data = when {
                // First time on this account: keep both sides.
                store.syncedUid != uid -> remote.copy(
                    name = remote.name.ifBlank { local.name },
                    inventory = (remote.inventory + local.inventory).distinctBy { it.id },
                    recipes = (remote.recipes + local.recipes).distinctBy { it.id },
                    shopping = (remote.shopping + local.shopping).distinctBy { it.id },
                )
                remote.updatedAt > local.updatedAt -> remote
                else -> local
            }
            store.save(data)
        }
        store.syncedUid = uid
        synced = true
        cloud.push(data)
    }

    fun signIn(mail: String, password: String, create: Boolean) = task(if (create) "Creating account…" else "Signing in…") {
        if (create) cloud.signUp(mail, password) else cloud.signIn(mail, password)
        email = cloud.email
        busy = "Syncing…"
        sync()
    }

    fun resetPassword(mail: String) = task("Sending…") {
        cloud.resetPassword(mail)
        message = "Password reset email sent."
    }

    fun signOut() {
        syncJob?.cancel()
        synced = false
        cloud.signOut()
        email = null
        store.syncedUid = ""
        store.clearImages()
        data = AppData()
        store.save(data)
    }

    // Settings

    fun saveSettings(s: Settings) {
        store.save(s)
        settings = store.settings()
    }

    fun savePreferences(p: Preferences) = update { it.copy(preferences = p) }
    fun saveName(name: String) = update { it.copy(name = name) }

    // Inventory

    fun upsert(item: Ingredient) = update { d ->
        val exists = d.inventory.any { it.id == item.id }
        d.copy(inventory = if (exists) d.inventory.map { if (it.id == item.id) item else it } else d.inventory + item)
    }

    fun remove(item: Ingredient) = update { d -> d.copy(inventory = d.inventory.filterNot { it.id == item.id }) }

    fun ingredient(name: String, quantity: Double, unit: String) =
        Ingredient(newId(), name, IngredientDb.find(name)?.category ?: "Oils and Other", quantity, unit)

    fun quickAdd(text: String) {
        pending = QuickParse.parse(text).map { ingredient(it.name, it.quantity, it.unit) }
    }

    fun confirmPending(chosen: List<Ingredient>) {
        update { it.copy(inventory = it.inventory + chosen) }
        pending = emptyList()
    }

    fun recognize(uri: Uri) = task("Looking at your photo…") {
        val context = getApplication<Application>()
        val (jpeg, file) = withContext(Dispatchers.IO) {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > 1600) decoder.setTargetSize(info.size.width * 1600 / longest, info.size.height * 1600 / longest)
            }
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            val file = File(context.filesDir, "photo_${System.currentTimeMillis()}.jpg").apply { writeBytes(bytes) }
            bytes to file
        }
        val found = api.recognize(Base64.encodeToString(jpeg, Base64.NO_WRAP))
        viewModelScope.launch { cloud.upload(file, "ingredients/${file.name}") }
        if (found.isEmpty()) message = "No ingredients recognised. Try a closer, brighter photo."
        pending = found.map {
            Ingredient(newId(), it.name, if (it.category in CATEGORIES) it.category else "Oils and Other",
                it.quantity, if (it.unit in UNITS) it.unit else "piece", if (it.state in STATES) it.state else "Fresh", photoPath = file.path)
        }
    }

    // Recipes

    fun recipe(id: String) = data.recipes.find { it.id == id }

    private fun stamp(recipes: List<Recipe>): List<Recipe> {
        val now = System.currentTimeMillis()
        return recipes.map { it.copy(id = newId(), createdAt = now) }
    }

    fun generate(onDone: () -> Unit) {
        if (Kitchen.usable(data.inventory, LocalDate.now()).isEmpty()) {
            message = "Add some ingredients to your kitchen first."
            return
        }
        task("Your AI chef is cooking up ideas…") {
            val made = stamp(api.recipes(data.inventory, data.preferences, avoid = data.recipes.take(15).map { it.title }))
            lastBatch = made.map { it.id }
            update { it.copy(recipes = made + it.recipes) }
            onDone()
        }
    }

    fun customize(base: Recipe, instruction: String, onDone: (String) -> Unit) = task("Adjusting the recipe…") {
        val made = stamp(api.recipes(data.inventory, data.preferences, base = base, instruction = instruction)).take(1)
        update { it.copy(recipes = made + it.recipes) }
        made.firstOrNull()?.let { onDone(it.id) }
    }

    fun edit(id: String, change: (Recipe) -> Recipe) = update { d -> d.copy(recipes = d.recipes.map { if (it.id == id) change(it) else it }) }

    fun delete(id: String) = update { d ->
        store.image(id).delete()
        d.copy(
            recipes = d.recipes.filterNot { it.id == id },
            plan = d.plan.mapValues { day -> day.value.filterValues { it != id } },
        )
    }

    fun savePersonal(title: String, servings: Int, ingredientText: String, stepText: String, onDone: () -> Unit) {
        val ingredients = ingredientText.lines().mapNotNull { QuickParse.one(it) }.map {
            RecipeIngredient(it.name, it.quantity, it.unit, Units.toGrams(it.quantity, it.unit, it.name),
                category = IngredientDb.find(it.name)?.category ?: "Oils and Other")
        }
        val recipe = Recipe(
            id = newId(), title = title.trim(), servings = servings.coerceAtLeast(1), ingredients = ingredients,
            steps = stepText.lines().filter { it.isNotBlank() }.map { Step(it.trim()) },
            createdAt = System.currentTimeMillis(), personal = true, favorite = true,
        )
        update { it.copy(recipes = listOf(recipe) + it.recipes) }
        onDone()
        calculateNutrition(recipe.id)
    }

    fun calculateNutrition(id: String) = task("Calculating nutrition…") {
        val recipe = recipe(id) ?: return@task
        val nutrition = api.nutrition(recipe)
        edit(id) { it.copy(nutrition = nutrition) }
    }

    // Images

    fun imageFile(key: String) = store.image(key)

    fun ensureImage(recipe: Recipe, stepIndex: Int? = null, force: Boolean = false) {
        val key = if (stepIndex == null) recipe.id else "${recipe.id}_step$stepIndex"
        if (store.image(key).exists() || key in imagesLoading) return
        if (!force && (key in imageErrors || (stepIndex == null && !settings.autoPhotos))) return
        imagesLoading += key
        imageErrors.remove(key)
        viewModelScope.launch {
            try {
                imageSlots.withPermit {
                    val file = store.image(key)
                    if (!cloud.download("recipes/$key.img", file)) {
                        val base64 = api.image(recipe, stepIndex?.let { recipe.steps[it].text }.orEmpty())
                        withContext(Dispatchers.IO) {
                            val temp = File(file.path + ".tmp")
                            temp.writeBytes(Base64.decode(base64, Base64.DEFAULT))
                            temp.renameTo(file)
                        }
                        cloud.upload(file, "recipes/$key.img")
                    }
                    imageVersions[key] = (imageVersions[key] ?: 0) + 1
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                imageErrors[key] = e.message ?: "Photo failed."
            } finally {
                imagesLoading -= key
            }
        }
    }

    // Shopping

    fun addMissing(recipe: Recipe) {
        val missing = Kitchen.availability(recipe, data.inventory, LocalDate.now()).missing.filterNot { it.optional }
        update { it.copy(shopping = Kitchen.addToShopping(it.shopping, missing, ::newId)) }
        message = if (missing.isEmpty()) "You already have everything." else "${missing.size} item(s) on your shopping list."
    }

    fun toggle(item: ShoppingItem) = update { d -> d.copy(shopping = d.shopping.map { if (it.id == item.id) it.copy(purchased = !it.purchased) else it }) }
    fun remove(item: ShoppingItem) = update { d -> d.copy(shopping = d.shopping.filterNot { it.id == item.id }) }

    fun movePurchasedToKitchen() = update { d ->
        val (bought, rest) = d.shopping.partition { it.purchased }
        d.copy(
            shopping = rest,
            inventory = d.inventory + bought.map {
                Ingredient(newId(), it.name, it.category, it.quantity, if (it.unit in UNITS) it.unit else "piece")
            },
        )
    }

    // Meal planner

    private fun setSlots(date: String, meals: Map<String, String>) =
        update { it.copy(plan = it.plan + (date to (it.plan[date].orEmpty() + meals))) }

    private suspend fun planSlots(date: String, slots: List<String>) {
        val planned = data.plan.values.flatMap { it.values }.mapNotNull { recipe(it)?.title }.takeLast(30)
        val made = stamp(api.recipes(data.inventory, data.preferences, slots = slots, avoid = planned))
        update { it.copy(recipes = made + it.recipes) }
        // Match by the model's slot label, then fall back to order.
        val meals = slots.mapIndexedNotNull { i, slot ->
            (made.find { it.mealSlot.equals(slot, true) } ?: made.getOrNull(i))?.let { slot to it.id }
        }.toMap()
        setSlots(date, meals)
    }

    fun generateDays(dates: List<String>) = task("Planning your meals…") {
        dates.forEachIndexed { i, date ->
            if (dates.size > 1) busy = "Planning day ${i + 1} of ${dates.size}…"
            planSlots(date, SLOTS)
        }
    }

    fun regenerate(date: String, slot: String) = task("Finding another $slot…") { planSlots(date, listOf(slot)) }
    fun assign(date: String, slot: String, recipeId: String) = setSlots(date, mapOf(slot to recipeId))

    fun logEaten(recipe: Recipe) {
        val n = recipe.nutrition?.perServing ?: run { message = "Nutrition is not available for this recipe yet."; return }
        update { d -> d.copy(eaten = (d.eaten + Eaten(LocalDate.now().toString(), recipe.id, recipe.title, n)).takeLast(300)) }
        message = "Added one serving to today."
    }

    fun undoEaten(entry: Eaten) = update { d -> d.copy(eaten = d.eaten - entry) }

    // Cooking timers

    fun startTimer(label: String, seconds: Int) {
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val timer = CookTimer(id, label, System.currentTimeMillis() + seconds * 1000L)
        timers += timer
        Alarms.schedule(getApplication(), timer)
    }

    fun stopTimer(timer: CookTimer) {
        timers -= timer
        Alarms.cancel(getApplication(), timer.id)
    }
}
