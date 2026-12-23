package com.smartkitchen.ai.data

import kotlinx.serialization.decodeFromString
import com.smartkitchen.ai.core.Ingredient
import com.smartkitchen.ai.core.Nutrition
import com.smartkitchen.ai.core.Preferences
import com.smartkitchen.ai.core.Recipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(message: String) : Exception(message)

@Serializable
data class Recognized(val name: String, val category: String = "Oils and Other", val quantity: Double = 1.0,
                      val unit: String = "piece", val state: String = "Fresh", val confidence: Double = 0.0)

@Serializable private data class RecipesResponse(val recipes: List<Recipe>)
@Serializable private data class RecognizeResponse(val ingredients: List<Recognized>)
@Serializable private data class ImageResponse(val data: String)

/** Talks to our own backend only. No AI or nutrition keys ever live in the app. */
class Api(private val settings: () -> Settings, private val idToken: suspend () -> String?) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS).callTimeout(300, TimeUnit.SECONDS).build()

    private suspend fun post(path: String, build: JsonObjectBuilder.() -> Unit): String = withContext(Dispatchers.IO) {
        val s = settings()
        if (s.serverUrl.isBlank()) throw ApiException("Set your server address under Profile > Server first.")
        val request = try {
            Request.Builder().url(s.serverUrl + path)
                .post(buildJsonObject(build).toString().toRequestBody("application/json".toMediaType()))
                .apply {
                    if (s.appToken.isNotBlank()) header("x-app-token", s.appToken)
                    idToken()?.let { header("Authorization", "Bearer $it") }
                }.build()
        } catch (e: IllegalArgumentException) {
            throw ApiException("The server address or token is not valid.")
        }
        try {
            client.newCall(request).await().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val message = runCatching { json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                    throw ApiException(message ?: "Server error (${res.code}).")
                }
                body
            }
        } catch (e: IOException) {
            throw ApiException("Could not reach the server. Check your internet connection and try again.")
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { c ->
        c.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = c.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) = c.resume(response)
        })
    }

    private inline fun <reified T> parse(body: String): T =
        runCatching { json.decodeFromString<T>(body) }.getOrElse { throw ApiException("The server sent an unexpected answer.") }

    private fun JsonObjectBuilder.kitchen(inventory: List<Ingredient>, preferences: Preferences) {
        put("today", LocalDate.now().toString())
        put("inventory", json.encodeToJsonElement(ListSerializer(Ingredient.serializer()), inventory.map { it.copy(photoPath = "") }))
        put("preferences", json.encodeToJsonElement(Preferences.serializer(), preferences))
    }

    suspend fun recipes(
        inventory: List<Ingredient>, preferences: Preferences, slots: List<String> = emptyList(),
        avoid: List<String> = emptyList(), base: Recipe? = null, instruction: String = "",
    ): List<Recipe> = parse<RecipesResponse>(post("/v1/recipes") {
        kitchen(inventory, preferences)
        put("slots", json.encodeToJsonElement(ListSerializer(String.serializer()), slots))
        put("avoid", json.encodeToJsonElement(ListSerializer(String.serializer()), avoid))
        if (base != null) {
            put("instruction", instruction)
            put("baseRecipe", json.encodeToJsonElement(Recipe.serializer(), base.copy(nutrition = null, notes = "")))
        }
    }).recipes

    suspend fun recognize(jpegBase64: String): List<Recognized> = parse<RecognizeResponse>(post("/v1/recognize") {
        put("imageBase64", jpegBase64)
        put("mimeType", "image/jpeg")
    }).ingredients

    suspend fun image(recipe: Recipe, step: String = ""): String = parse<ImageResponse>(post("/v1/image") {
        put("title", recipe.title)
        put("appearance", recipe.appearance)
        if (step.isNotEmpty()) put("step", step)
        putJsonArray("ingredients") { recipe.ingredients.forEach { add(it.name) } }
    }).data

    suspend fun nutrition(recipe: Recipe): Nutrition = parse(post("/v1/nutrition") {
        put("servings", recipe.servings)
        putJsonArray("ingredients") {
            recipe.ingredients.forEach { addJsonObject { put("name", it.name); put("grams", it.grams) } }
        }
    })
}
