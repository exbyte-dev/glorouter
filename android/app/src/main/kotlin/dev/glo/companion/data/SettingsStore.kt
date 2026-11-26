package dev.glo.companion.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.glo.companion.BuildConfig
import dev.glo.companion.net.HostValidation
import dev.glo.companion.net.RouterCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * What the user has told the app about their router.
 *
 * There is no config file and no hardcoded address: [DEFAULT_HOST] is only the
 * value the field starts out holding, and it is editable like any other.
 */
data class RouterSettings(
    val host: String = DEFAULT_HOST,
    val username: String = DEFAULT_USERNAME,
    val password: String = "",
    val pollSeconds: Int = DEFAULT_POLL_SECONDS,
    val demoMode: Boolean = false,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
) {
    /**
     * Both an address we will talk to and a password to talk with — or demo
     * mode, which needs neither because it never leaves the process.
     */
    val isConfigured: Boolean
        get() = demoMode || (HostValidation.isValid(host) && password.isNotEmpty())

    fun credentials(): RouterCredentials =
        RouterCredentials(host = host, username = username, password = password)

    companion object {
        /** The usual gateway for this hardware. A starting point, not a constraint. */
        const val DEFAULT_HOST = "192.168.8.1"
        const val DEFAULT_USERNAME = "admin"
        const val DEFAULT_POLL_SECONDS = 5

        val POLL_CHOICES = listOf(3, 5, 10, 30)
    }
}

/** Light, dark, or whatever the system is set to. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "router")

class SettingsStore(context: Context) {

    private val store = context.applicationContext.dataStore

    val settings: Flow<RouterSettings> = store.data.map { prefs ->
        RouterSettings(
            host = prefs[KEY_HOST] ?: BuildConfig.PRESET_HOST.ifEmpty { RouterSettings.DEFAULT_HOST },
            username = prefs[KEY_USERNAME] ?: RouterSettings.DEFAULT_USERNAME,
            // Stored sealed; an unrecoverable value reads back empty, which
            // presents as "not configured" and re-prompts.
            // Until something is saved, a hand-off build's preset stands in,
            // so it opens straight onto the router with nothing to type.
            password = prefs[KEY_PASSWORD]?.let { SecretCipher.open(it) } ?: BuildConfig.PRESET_PASSWORD,
            pollSeconds = prefs[KEY_POLL_SECONDS] ?: RouterSettings.DEFAULT_POLL_SECONDS,
            demoMode = prefs[KEY_DEMO_MODE] ?: false,
            theme = ThemeChoice.entries.firstOrNull { it.name == prefs[KEY_THEME] } ?: ThemeChoice.SYSTEM,
        )
    }

    suspend fun current(): RouterSettings = settings.first()

    suspend fun save(host: String, username: String, password: String) {
        val cleanHost = HostValidation.normalize(host)
        val cleanUsername = username.trim().ifEmpty { RouterSettings.DEFAULT_USERNAME }
        store.edit { prefs ->
            prefs[KEY_HOST] = cleanHost
            prefs[KEY_USERNAME] = cleanUsername
            prefs[KEY_PASSWORD] = SecretCipher.seal(password)
        }
    }

    suspend fun setPollSeconds(seconds: Int) {
        store.edit { prefs -> prefs[KEY_POLL_SECONDS] = seconds }
    }

    suspend fun setDemoMode(enabled: Boolean) {
        store.edit { prefs -> prefs[KEY_DEMO_MODE] = enabled }
    }

    suspend fun setTheme(theme: ThemeChoice) {
        store.edit { prefs -> prefs[KEY_THEME] = theme.name }
    }

    private companion object {
        val KEY_THEME = stringPreferencesKey("theme")
        val KEY_HOST = stringPreferencesKey("host")
        val KEY_USERNAME = stringPreferencesKey("username")
        val KEY_PASSWORD = stringPreferencesKey("password_sealed")
        val KEY_POLL_SECONDS = intPreferencesKey("poll_seconds")
        val KEY_DEMO_MODE = booleanPreferencesKey("demo_mode")
    }
}
