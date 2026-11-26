package dev.glo.companion.data

import android.content.Context

/**
 * The app's long-lived objects, built once per process.
 *
 * Every screen shares one [RouterRepository], and with it one router session.
 * The device keeps a single session per login, so a second client logging in
 * for the inbox would quietly end the one the signal poll is using.
 *
 * The Quick Settings tile keeps its own repository on purpose: it runs when
 * the app may not be, and has no business touching the app's session state.
 */
class AppGraph private constructor(context: Context) {
    val settingsStore = SettingsStore(context)
    val repository = RouterRepository.from(settingsStore)
    val statusCache = StatusCache(context)
    val ussdCodes = UssdCodeStore(context)

    companion object {
        @Volatile private var instance: AppGraph? = null

        fun get(context: Context): AppGraph = instance ?: synchronized(this) {
            instance ?: AppGraph(context.applicationContext).also { instance = it }
        }
    }
}
