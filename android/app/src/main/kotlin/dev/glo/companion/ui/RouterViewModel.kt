package dev.glo.companion.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.glo.companion.data.AppGraph
import dev.glo.companion.data.NetModeState
import dev.glo.companion.data.RouterSettings
import dev.glo.companion.data.RouterStatus
import dev.glo.companion.data.SignalHistory
import dev.glo.companion.data.SignalSample
import dev.glo.companion.data.ThemeChoice
import dev.glo.companion.net.NetworkMode
import dev.glo.companion.net.RouterException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StatusUiState(
    val status: RouterStatus? = null,
    val mode: NetModeState? = null,
    /** Shown only once failures are persistent; see [FAIL_THRESHOLD]. */
    val error: String? = null,
    val lastUpdatedEpochMs: Long? = null,
    val everLoaded: Boolean = false,
    val refreshing: Boolean = false,
    /** The mode being applied right now, if any. */
    val changingMode: NetworkMode? = null,
    /** The walk-test trace, appended on every successful poll. */
    val history: SignalHistory = SignalHistory(),
    /** The cellular data switch, when the router let us read it. */
    val dataEnabled: Boolean? = null,
    /** The data switch value being applied right now, if any. */
    val changingData: Boolean? = null,
) {
    companion object {
        /**
         * Consecutive failures before the banner appears, ported from
         * POLL_FAIL_THRESHOLD in the Python dashboard's signal.js. One dropped
         * poll on a busy embedded device is normal and should not flash an
         * error over readings that are still on screen.
         */
        const val FAIL_THRESHOLD = 2
    }
}

class RouterViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = AppGraph.get(application)
    private val settingsStore = graph.settingsStore
    private val repository = graph.repository
    private val statusCache = graph.statusCache

    val settings: StateFlow<RouterSettings?> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _state = MutableStateFlow(StatusUiState())
    val state: StateFlow<StatusUiState> = _state.asStateFlow()

    private var consecutiveFailures = 0
    private var inFlight: Job? = null

    /**
     * One poll: signal and configured mode together, in a single read.
     *
     * The mode is refreshed on every poll, not just on first load. It has to be:
     * a mode changed from the router's own web UI otherwise never shows up here,
     * and a stale mode on screen next to a live signal reading looks exactly
     * like the app misreporting the signal.
     *
     * Overlapping calls are dropped rather than queued — the same guard the web
     * dashboard uses. The device is slow enough that a backlog of polls would
     * simply pile up behind the client's mutex.
     */
    fun refresh() {
        if (inFlight?.isActive == true) return
        inFlight = viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                // Read from the store rather than the settings StateFlow: that
                // flow lags the DataStore write, so just after setDemoMode(true)
                // it can still say false while the repository is already
                // serving demo data — which would cache a fictional reading.
                val demoMode = settingsStore.current().demoMode
                val snapshot = repository.snapshot()
                consecutiveFailures = 0
                // Kept for the Quick Settings tile, which cannot poll on its
                // own. Never written in demo mode: the tile sits outside the
                // app and must not report signal from a router that is not there.
                if (!demoMode) {
                    statusCache.store(snapshot.status.reading)
                }
                _state.update {
                    it.copy(
                        status = snapshot.status,
                        // Keep the last known mode when this poll could not read
                        // one (no session), rather than blanking the card.
                        mode = snapshot.mode ?: it.mode,
                        dataEnabled = snapshot.dataEnabled ?: it.dataEnabled,
                        error = null,
                        lastUpdatedEpochMs = System.currentTimeMillis(),
                        everLoaded = true,
                        refreshing = false,
                        history = it.history.plus(
                            SignalSample(
                                atMs = System.currentTimeMillis(),
                                rsrp = snapshot.status.rsrpDbm?.takeIf { snapshot.status.hasService },
                                rssi = snapshot.status.rssiDbm?.takeIf { snapshot.status.hasService },
                                bars = snapshot.status.deviceBars.toIntOrNull()?.takeIf { snapshot.status.hasService },
                            ),
                        ),
                    )
                }
            } catch (e: RouterException) {
                consecutiveFailures++
                _state.update {
                    it.copy(
                        refreshing = false,
                        error = if (consecutiveFailures >= StatusUiState.FAIL_THRESHOLD) {
                            friendly(e)
                        } else {
                            it.error
                        },
                    )
                }
            }
        }
    }

    /**
     * Changes the network mode, then shows whatever the router reports
     * afterwards rather than assuming the request took.
     */
    fun setMode(mode: NetworkMode) {
        if (_state.value.changingMode != null) return
        _state.update { it.copy(changingMode = mode, error = null) }
        viewModelScope.launch {
            try {
                val applied = repository.setMode(mode)
                _state.update { it.copy(mode = applied, changingMode = null) }
            } catch (e: RouterException) {
                // Unlike a failed poll this is shown immediately: the user just
                // pressed something and is owed an answer about it.
                _state.update { it.copy(changingMode = null, error = friendly(e)) }
            }
        }
    }

    /** Turns mobile data on or off and shows what the router reports after. */
    fun setDataEnabled(enabled: Boolean) {
        if (_state.value.changingData != null) return
        _state.update { it.copy(changingData = enabled, error = null) }
        viewModelScope.launch {
            try {
                val applied = repository.setDataEnabled(enabled)
                _state.update { it.copy(dataEnabled = applied, changingData = null) }
            } catch (e: RouterException) {
                _state.update { it.copy(changingData = null, error = friendly(e)) }
            }
        }
    }

    fun saveSettings(host: String, username: String, password: String) {
        viewModelScope.launch {
            settingsStore.save(host, username, password)
            // A fresh client even if nothing changed: re-saving the same
            // password is how someone says "try again".
            repository.reset()
            // Credentials changed, so nothing on screen is trustworthy any more.
            consecutiveFailures = 0
            _state.value = StatusUiState()
            refresh()
        }
    }

    /** One more sign-in attempt, on request. Never automatic after a refusal. */
    fun retrySignIn() {
        viewModelScope.launch {
            repository.reset()
            consecutiveFailures = 0
            refresh()
        }
    }

    fun setPollSeconds(seconds: Int) {
        viewModelScope.launch { settingsStore.setPollSeconds(seconds) }
    }

    fun setTheme(theme: ThemeChoice) {
        viewModelScope.launch { settingsStore.setTheme(theme) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun setDemoMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setDemoMode(enabled)
            // The data source changed, so nothing on screen still applies.
            consecutiveFailures = 0
            _state.value = StatusUiState()
            refresh()
        }
    }
}
