package app.puls3.news.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "puls3_settings")

data class Puls3Settings(
    val feedUrl: String = DEFAULT_FEED_URL,
    val hasGeminiKey: Boolean = false,
    val breakingEnabled: Boolean = true,
    val breakingThreshold: Int = 8,
    val quietStart: String = "22:00",
    val quietEnd: String = "06:30",
    val lastSyncLabel: String = "Not synced yet",
    val themeMode: String = "system",
    val dynamicColor: Boolean = true
) {
    companion object {
        const val DEFAULT_FEED_URL = "https://YOUR_GITHUB_USERNAME.github.io/puls3/feed.json"
    }
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val FEED_URL = stringPreferencesKey("feed_url")
        val GEMINI_KEY_ENC = stringPreferencesKey("gemini_key_enc")
        val BREAKING_ENABLED = booleanPreferencesKey("breaking_enabled")
        val BREAKING_THRESHOLD = intPreferencesKey("breaking_threshold")
        val QUIET_START = stringPreferencesKey("quiet_start")
        val QUIET_END = stringPreferencesKey("quiet_end")
        val LAST_SYNC_LABEL = stringPreferencesKey("last_sync_label")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
    }

    val settingsFlow: Flow<Puls3Settings> = context.dataStore.data.map { prefs ->
        Puls3Settings(
            feedUrl = prefs[Keys.FEED_URL] ?: Puls3Settings.DEFAULT_FEED_URL,
            hasGeminiKey = !prefs[Keys.GEMINI_KEY_ENC].isNullOrBlank(),
            breakingEnabled = prefs[Keys.BREAKING_ENABLED] ?: true,
            breakingThreshold = prefs[Keys.BREAKING_THRESHOLD] ?: 8,
            quietStart = prefs[Keys.QUIET_START] ?: "22:00",
            quietEnd = prefs[Keys.QUIET_END] ?: "06:30",
            lastSyncLabel = prefs[Keys.LAST_SYNC_LABEL] ?: "Not synced yet",
            themeMode = prefs[Keys.THEME_MODE] ?: "system",
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true
        )
    }

    suspend fun getSettings(): Puls3Settings = settingsFlow.first()

    suspend fun getGeminiApiKey(): String {
        val enc = context.dataStore.data.first()[Keys.GEMINI_KEY_ENC].orEmpty()
        return KeystoreCrypto.decrypt(enc)
    }

    suspend fun setGeminiApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        context.dataStore.edit { prefs ->
            prefs[Keys.GEMINI_KEY_ENC] = if (trimmed.isEmpty()) "" else KeystoreCrypto.encrypt(trimmed)
        }
    }

    suspend fun setFeedUrl(url: String) {
        context.dataStore.edit { it[Keys.FEED_URL] = url.trim() }
    }

    suspend fun setBreakingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BREAKING_ENABLED] = enabled }
    }

    suspend fun setBreakingThreshold(threshold: Int) {
        context.dataStore.edit { it[Keys.BREAKING_THRESHOLD] = threshold.coerceIn(7, 9) }
    }

    suspend fun setQuietHours(start: String, end: String) {
        context.dataStore.edit {
            it[Keys.QUIET_START] = start.trim()
            it[Keys.QUIET_END] = end.trim()
        }
    }

    suspend fun setLastSyncLabel(label: String) {
        context.dataStore.edit { it[Keys.LAST_SYNC_LABEL] = label }
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }
}
