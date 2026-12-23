package com.smartkitchen.ai.data

import kotlinx.serialization.decodeFromString
import android.content.Context
import android.util.AtomicFile
import com.smartkitchen.ai.BuildConfig
import com.smartkitchen.ai.core.AppData
import kotlinx.serialization.json.Json
import java.io.File

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

data class Settings(
    val serverUrl: String,
    val appToken: String,
    val darkMode: String,
    val autoPhotos: Boolean,
)

/** On-device persistence. The app is fully usable offline for everything except AI calls. */
class Store(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "data.json"))
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val images = File(context.filesDir, "images").apply { mkdirs() }

    fun load(): AppData = try {
        json.decodeFromString<AppData>(file.readFully().decodeToString())
    } catch (e: Exception) {
        // Keep an unreadable file for recovery instead of silently overwriting it.
        if (file.baseFile.exists()) file.baseFile.copyTo(File(context.filesDir, "data.corrupt.json"), overwrite = true)
        AppData()
    }

    @Synchronized
    fun save(data: AppData) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(AppData.serializer(), data).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun settings() = Settings(
        serverUrl = prefs.getString("serverUrl", null) ?: BuildConfig.DEFAULT_SERVER_URL,
        appToken = prefs.getString("appToken", "") ?: "",
        darkMode = prefs.getString("darkMode", "System") ?: "System",
        autoPhotos = prefs.getBoolean("autoPhotos", true),
    )

    fun save(s: Settings) {
        prefs.edit().putString("serverUrl", s.serverUrl.trim().trimEnd('/')).putString("appToken", s.appToken.trim())
            .putString("darkMode", s.darkMode).putBoolean("autoPhotos", s.autoPhotos).apply()
    }

    var syncedUid: String
        get() = prefs.getString("syncedUid", "") ?: ""
        set(v) = prefs.edit().putString("syncedUid", v).apply()

    /** key is a recipe id, or "<recipeId>_step<n>". */
    fun image(key: String) = File(images, "$key.img")

    fun clearImages() {
        images.listFiles()?.forEach { it.delete() }
    }
}
