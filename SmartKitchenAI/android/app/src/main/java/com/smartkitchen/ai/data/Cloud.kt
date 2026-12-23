package com.smartkitchen.ai.data

import kotlinx.serialization.decodeFromString
import android.content.Context
import android.net.Uri
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.smartkitchen.ai.BuildConfig
import com.smartkitchen.ai.core.AppData
import com.smartkitchen.ai.core.Recipe
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * Optional Firebase layer. Configured through Gradle properties, so the project
 * builds and runs without google-services.json (the app then stays on-device).
 */
class Cloud(context: Context) {
    val enabled = BuildConfig.FIREBASE_API_KEY.isNotBlank() && BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
        BuildConfig.FIREBASE_PROJECT_ID.isNotBlank()

    init {
        if (enabled && FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApiKey(BuildConfig.FIREBASE_API_KEY)
                    .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                    .setStorageBucket(BuildConfig.FIREBASE_BUCKET.ifBlank { null })
                    .build(),
            )
        }
    }

    private val auth get() = FirebaseAuth.getInstance()
    private val userDoc get() = FirebaseFirestore.getInstance().collection("users").document(requireNotNull(uid))
    private val pushed = mutableMapOf<String, String>()

    val uid: String? get() = if (enabled) auth.currentUser?.uid else null
    val email: String? get() = if (enabled) auth.currentUser?.email else null

    suspend fun idToken(): String? =
        if (uid == null) null else runCatching { auth.currentUser?.getIdToken(false)?.await()?.token }.getOrNull()

    suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun signUp(email: String, password: String) {
        auth.createUserWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun resetPassword(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    fun signOut() {
        pushed.clear()
        if (enabled) auth.signOut()
    }

    /** Null when this account has nothing saved yet. */
    suspend fun pull(): AppData? {
        if (uid == null) return null
        val state = userDoc.get().await().getString("state") ?: return null
        val recipes = userDoc.collection("recipes").get().await().documents.mapNotNull { doc ->
            val raw = doc.getString("json") ?: return@mapNotNull null
            runCatching { json.decodeFromString<Recipe>(raw) }.getOrNull()?.also { pushed[it.id] = raw }
        }
        return json.decodeFromString<AppData>(state).copy(recipes = recipes.sortedByDescending { it.createdAt })
    }

    /** One document for kitchen state and one per recipe, writing only what changed. */
    suspend fun push(data: AppData) {
        if (uid == null) return
        val inventory = data.inventory.map { it.copy(photoPath = "") }
        val state = json.encodeToString(AppData.serializer(), data.copy(recipes = emptyList(), inventory = inventory))
        userDoc.set(mapOf("state" to state, "updatedAt" to data.updatedAt)).await()
        val recipes = userDoc.collection("recipes")
        for (recipe in data.recipes) {
            val raw = json.encodeToString(Recipe.serializer(), recipe)
            if (pushed[recipe.id] != raw) {
                recipes.document(recipe.id).set(mapOf("json" to raw)).await()
                pushed[recipe.id] = raw
            }
        }
        for (id in pushed.keys - data.recipes.map { it.id }.toSet()) {
            recipes.document(id).delete().await()
            pushed.remove(id)
        }
    }

    private fun fileRef(path: String) =
        FirebaseStorage.getInstance().reference.child("users/${requireNotNull(uid)}/$path")

    suspend fun upload(file: File, path: String) {
        if (uid == null || BuildConfig.FIREBASE_BUCKET.isBlank()) return
        runCatching { fileRef(path).putFile(Uri.fromFile(file)).await() }
    }

    suspend fun download(path: String, target: File): Boolean {
        if (uid == null || BuildConfig.FIREBASE_BUCKET.isBlank()) return false
        val temp = File(target.path + ".part")
        return runCatching { fileRef(path).getFile(temp).await(); temp.renameTo(target) }.getOrDefault(false)
    }
}
