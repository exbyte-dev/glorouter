package dev.glo.companion.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.glo.companion.data.AppGraph
import dev.glo.companion.data.DemoSpeedTester
import dev.glo.companion.data.HttpSpeedTester
import dev.glo.companion.data.SpeedPhase
import dev.glo.companion.data.SpeedResult
import dev.glo.companion.data.SpeedTarget
import dev.glo.companion.data.SpeedTestFailed
import dev.glo.companion.data.SpeedTester
import dev.glo.companion.data.UssdCode
import dev.glo.companion.net.SmsMessage
import dev.glo.companion.net.UssdState
import dev.glo.companion.net.RouterException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Calls [reset] whenever the router behind the shared repository changes —
 * new credentials, or demo mode switched on or off — because nothing the
 * screen holds from the previous router still applies.
 */
private fun AndroidViewModel.onRouterChange(graph: AppGraph, reset: () -> Unit) {
    graph.settingsStore.settings
        .map { it.demoMode to it.credentials() }
        .distinctUntilChanged()
        .drop(1)
        .onEach { reset() }
        .launchIn(viewModelScope)
}

// --- Messages ---------------------------------------------------------------

data class MessagesUiState(
    val messages: List<SmsMessage> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    /** A write in flight: mark read, delete or send. Disables the controls. */
    val working: Boolean = false,
    val sending: Boolean = false,
    val selecting: Boolean = false,
    val selected: Set<String> = emptySet(),
    val error: String? = null,
    /** A one-off confirmation, e.g. "Message sent". */
    val notice: String? = null,
) {
    /**
     * Counted from the rows, never read from `sms_unread_num`, which was seen
     * reporting 0 with unread rows still in the inbox. A badge that disagrees
     * with the list beneath it is worse than no badge.
     */
    val unread: Int get() = messages.count { it.unread }
}

/** What the Messages tab can ask for; the ViewModel is the real one. */
interface MessagesActions {
    fun ensureLoaded()
    fun refresh()
    fun setSelecting(on: Boolean)
    fun toggle(id: String)
    fun selectAll()
    fun markRead(ids: Collection<String>)
    fun delete(ids: Collection<String>)
    fun send(number: String, text: String, onSent: () -> Unit)
    fun consumeNotice()
    fun dismissError()
}

class MessagesViewModel(application: Application) : AndroidViewModel(application), MessagesActions {
    private val graph = AppGraph.get(application)
    private val repository = graph.repository

    private val _state = MutableStateFlow(MessagesUiState())
    val state: StateFlow<MessagesUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        onRouterChange(graph) {
            loadJob?.cancel()
            _state.value = MessagesUiState()
        }
    }

    /** One read to put a number on the tab; repeated only when asked for. */
    override fun ensureLoaded() {
        if (!_state.value.loaded) refresh()
    }

    override fun refresh() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val messages = repository.messages()
                _state.update { current ->
                    current.copy(
                        messages = messages,
                        loaded = true,
                        loading = false,
                        error = null,
                        // Selection survives a refresh only for rows still there.
                        selected = current.selected.intersect(messages.map { it.id }.toSet()),
                    )
                }
            } catch (e: RouterException) {
                _state.update { it.copy(loading = false, loaded = true, error = e.message) }
            }
        }
    }

    override fun setSelecting(on: Boolean) = _state.update { it.copy(selecting = on, selected = emptySet()) }

    override fun toggle(id: String) = _state.update {
        val next = if (id in it.selected) it.selected - id else it.selected + id
        it.copy(selected = next, selecting = true)
    }

    override fun selectAll() = _state.update { s -> s.copy(selected = s.messages.map { it.id }.toSet()) }

    override fun markRead(ids: Collection<String>) = write(ids, "Marked as read") { repository.markRead(it) }

    override fun delete(ids: Collection<String>) = write(ids, "Deleted") { repository.deleteSms(it) }

    private fun write(ids: Collection<String>, done: String, action: suspend (Collection<String>) -> Int) {
        if (ids.isEmpty() || _state.value.working) return
        viewModelScope.launch {
            _state.update { it.copy(working = true, error = null) }
            try {
                val count = action(ids)
                _state.update {
                    it.copy(working = false, selecting = false, selected = emptySet(),
                        notice = "$done ($count)")
                }
                loadJob?.cancel()
                refresh()
            } catch (e: RouterException) {
                _state.update { it.copy(working = false, error = e.message) }
            }
        }
    }

    /** Returns through [onSent] only once the network confirms delivery. */
    override fun send(number: String, text: String, onSent: () -> Unit) {
        if (_state.value.sending) return
        viewModelScope.launch {
            _state.update { it.copy(sending = true, error = null) }
            try {
                repository.sendSms(number, text)
                _state.update { it.copy(sending = false, notice = "Message sent") }
                onSent()
                loadJob?.cancel()
                refresh()
            } catch (e: RouterException) {
                _state.update { it.copy(sending = false, error = e.message) }
            }
        }
    }

    override fun consumeNotice() = _state.update { it.copy(notice = null) }
    override fun dismissError() = _state.update { it.copy(error = null) }
}

// --- USSD -------------------------------------------------------------------

/** One exchange in a USSD session, shown as a conversation. */
data class UssdTurn(val outgoing: Boolean, val text: String, val isError: Boolean = false)

data class UssdUiState(
    val turns: List<UssdTurn> = emptyList(),
    val busy: Boolean = false,
    /** True while the network is waiting on a menu reply. */
    val awaitingReply: Boolean = false,
)

interface UssdActions {
    fun send(code: String)
    fun reply(text: String)
    fun cancel()
    fun clear()
    fun saveCode(label: String, code: String)
    fun removeCode(label: String)
}

class UssdViewModel(application: Application) : AndroidViewModel(application), UssdActions {
    private val graph = AppGraph.get(application)
    private val repository = graph.repository
    private val codeStore = graph.ussdCodes

    private val _state = MutableStateFlow(UssdUiState())
    val state: StateFlow<UssdUiState> = _state.asStateFlow()

    val codes: StateFlow<List<UssdCode>> = codeStore.codes
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        onRouterChange(graph) { _state.value = UssdUiState() }
    }

    /** Starting a new code always begins a fresh conversation. */
    override fun send(code: String) {
        val clean = code.trim()
        if (clean.isEmpty()) return
        run(UssdTurn(true, clean), fresh = true) { repository.ussdSend(clean) }
    }

    override fun reply(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        run(UssdTurn(true, clean), fresh = false) { repository.ussdReply(clean) }
    }

    private fun run(
        outgoing: UssdTurn,
        fresh: Boolean,
        call: suspend () -> dev.glo.companion.net.UssdResult,
    ) {
        if (_state.value.busy) return
        _state.update {
            it.copy(turns = (if (fresh) emptyList() else it.turns) + outgoing, busy = true, awaitingReply = false)
        }
        viewModelScope.launch {
            val turn = try {
                val result = call()
                when (result.state) {
                    UssdState.COMPLETE, UssdState.PROMPT -> UssdTurn(false, result.text)
                    UssdState.TIMEOUT -> UssdTurn(false, "No response from the network.", isError = true)
                    UssdState.ERROR -> UssdTurn(false, "USSD error: ${result.text}", isError = true)
                } to (result.state == UssdState.PROMPT)
            } catch (e: RouterException) {
                UssdTurn(false, e.message.orEmpty(), isError = true) to false
            }
            _state.update { it.copy(turns = it.turns + turn.first, busy = false, awaitingReply = turn.second) }
        }
    }

    override fun cancel() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val note = try {
                repository.ussdCancel()
                UssdTurn(false, "Session ended.")
            } catch (e: RouterException) {
                UssdTurn(false, e.message.orEmpty(), isError = true)
            }
            _state.update { it.copy(turns = it.turns + note, busy = false, awaitingReply = false) }
        }
    }

    override fun clear() {
        if (!_state.value.busy) _state.value = UssdUiState()
    }

    override fun saveCode(label: String, code: String) {
        if (label.isBlank() || code.isBlank()) return
        viewModelScope.launch { codeStore.save(label, code) }
    }

    override fun removeCode(label: String) {
        viewModelScope.launch { codeStore.remove(label) }
    }
}

// --- Speed test -------------------------------------------------------------

data class SpeedUiState(
    val result: SpeedResult = SpeedResult(),
    val running: Boolean = false,
    val phase: SpeedPhase? = null,
    /** The in-flight Mbps figure for [phase], while it is measuring. */
    val live: Double? = null,
    val error: String? = null,
    val finishedAtMs: Long? = null,
)

interface SpeedActions {
    fun run()
    fun stop()
}

class SpeedViewModel(application: Application) : AndroidViewModel(application), SpeedActions {
    private val graph = AppGraph.get(application)
    private val target = SpeedTarget()

    private val _state = MutableStateFlow(SpeedUiState())
    val state: StateFlow<SpeedUiState> = _state.asStateFlow()
    private var job: Job? = null
    private var tester: SpeedTester? = null

    val targetHost: String get() = target.hostLabel

    init {
        onRouterChange(graph) {
            job?.cancel()
            tester?.cancel()
            _state.value = SpeedUiState()
        }
    }

    override fun run() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            // Demo mode promises no network traffic, the speed test included.
            val demo = graph.settingsStore.current().demoMode
            val tester = (if (demo) DemoSpeedTester() else HttpSpeedTester(target)).also { tester = it }
            _state.value = SpeedUiState(running = true)
            try {
                val result = tester.run { phase, partial, live ->
                    _state.update { it.copy(phase = phase, result = partial, live = live) }
                }
                _state.update {
                    SpeedUiState(result = result, finishedAtMs = System.currentTimeMillis())
                }
            } catch (e: SpeedTestFailed) {
                _state.update { it.copy(running = false, phase = null, live = null, error = e.message) }
            }
        }
    }

    override fun onCleared() {
        tester?.cancel()
    }

    override fun stop() {
        job?.cancel()
        tester?.cancel()
        _state.update { it.copy(running = false, phase = null, live = null) }
    }
}
