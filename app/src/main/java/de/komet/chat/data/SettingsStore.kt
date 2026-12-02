package de.komet.chat.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kometDataStore: DataStore<Preferences> by preferencesDataStore(name = "komet_settings")

data class AppSettings(
    val defaultMode: String = "local:FAST",
    val temperature: Float = 0.8f,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val imageDetail: Int = 280,
    val useGpu: Boolean = true,
    val thinking: Boolean = true,
    val appLock: Boolean = false,
)

const val DEFAULT_SYSTEM_PROMPT =
    "Du bist Komet, ein knapper, direkter Assistent. Antworte in der Sprache des Nutzers, " +
        "standardmäßig auf Deutsch. Keine Floskeln, keine Wiederholung der Frage, keine " +
        "Aufzählung ohne Inhalt. Bei Code: vollständige, lauffähige Snippets. Wenn du etwas " +
        "nicht weißt, sag es klar."

class SettingsStore(context: Context) {
    private val store = context.applicationContext.kometDataStore

    private object Keys {
        val defaultMode = stringPreferencesKey("default_mode")
        val temperature = floatPreferencesKey("temperature")
        val systemPrompt = stringPreferencesKey("system_prompt")
        val imageDetail = intPreferencesKey("image_detail")
        val useGpu = booleanPreferencesKey("use_gpu")
        val thinking = booleanPreferencesKey("thinking")
        val appLock = booleanPreferencesKey("app_lock")
    }

    val flow: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            defaultMode = prefs[Keys.defaultMode] ?: "local:FAST",
            temperature = prefs[Keys.temperature] ?: 0.8f,
            systemPrompt = prefs[Keys.systemPrompt] ?: DEFAULT_SYSTEM_PROMPT,
            imageDetail = prefs[Keys.imageDetail] ?: 280,
            useGpu = prefs[Keys.useGpu] ?: true,
            thinking = prefs[Keys.thinking] ?: true,
            appLock = prefs[Keys.appLock] ?: false,
        )
    }

    suspend fun setDefaultMode(mode: String) = store.edit { it[Keys.defaultMode] = mode }
    suspend fun setTemperature(value: Float) = store.edit { it[Keys.temperature] = value }
    suspend fun setSystemPrompt(value: String) = store.edit { it[Keys.systemPrompt] = value }
    suspend fun setImageDetail(value: Int) = store.edit { it[Keys.imageDetail] = value }
    suspend fun setUseGpu(value: Boolean) = store.edit { it[Keys.useGpu] = value }
    suspend fun setThinking(value: Boolean) = store.edit { it[Keys.thinking] = value }
    suspend fun setAppLock(value: Boolean) = store.edit { it[Keys.appLock] = value }
}
