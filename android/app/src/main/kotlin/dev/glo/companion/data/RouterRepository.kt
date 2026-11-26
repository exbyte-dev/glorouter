package dev.glo.companion.data

import dev.glo.companion.net.DemoTransport
import dev.glo.companion.net.HiLinkClient
import dev.glo.companion.net.HiLinkProtocol
import dev.glo.companion.net.HiLinkXml
import dev.glo.companion.net.LoginFailed
import dev.glo.companion.net.NetworkMode
import dev.glo.companion.net.RouterCredentials
import dev.glo.companion.net.RouterException
import dev.glo.companion.net.RouterBusy
import dev.glo.companion.net.RouterRejected
import dev.glo.companion.net.SmsMessage
import dev.glo.companion.net.UssdResult
import dev.glo.companion.net.smsDelete
import dev.glo.companion.net.smsList
import dev.glo.companion.net.smsMarkRead
import dev.glo.companion.net.smsSend
import dev.glo.companion.net.ussdRelease
import dev.glo.companion.net.ussdSend
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One poll's worth of everything the screen shows. */
data class RouterSnapshot(
    val status: RouterStatus,
    /** Null when there was no session to read it with. */
    val mode: NetModeState?,
    /** The cellular data switch; null when unreadable. */
    val dataEnabled: Boolean?,
)

/**
 * Owns the [HiLinkClient] and turns its XML into the app's models.
 *
 * The client is rebuilt whenever the saved credentials change. That also
 * clears its memory of a refused password, which is the one thing that lets
 * it try logging in again.
 */
class RouterRepository(
    private val credentialsProvider: suspend () -> RouterCredentials,
    private val clientFactory: (RouterCredentials) -> HiLinkClient = { HiLinkClient(it) },
) {
    private val mutex = Mutex()
    private var cachedClient: HiLinkClient? = null
    private var cachedCredentials: RouterCredentials? = null

    /**
     * Drops the client, and with it any remembered refusal, so the next call
     * logs in afresh. Called when the user saves settings or taps Try again:
     * saving the *same* password must still be allowed one more attempt,
     * which comparing credentials alone would never give it.
     */
    suspend fun reset() = mutex.withLock {
        cachedClient = null
        cachedCredentials = null
    }

    private suspend fun client(): HiLinkClient = mutex.withLock {
        val credentials = credentialsProvider()
        val existing = cachedClient
        if (existing != null && cachedCredentials == credentials) {
            existing
        } else {
            clientFactory(credentials).also {
                cachedClient = it
                cachedCredentials = credentials
            }
        }
    }

    /** Reads that should not sink the whole poll when one endpoint misbehaves. */
    private suspend fun <T> optional(block: suspend () -> T): T? =
        try { block() } catch (e: RouterException) { null }

    /**
     * One poll. `monitoring/status` needs no session, so a failed login still
     * leaves the bars, the connection and the network type, as glorouter's
     * dashboard shows them. Everything else is best-effort on top.
     */
    suspend fun snapshot(): RouterSnapshot {
        val client = client()
        var note: String? = null
        var issue: LoginIssue? = null
        var code: String? = null
        val authed = try {
            client.ensureAuth()
            true
        } catch (e: LoginFailed) {
            note = e.message
            code = e.code
            issue = when {
                e is RouterBusy -> LoginIssue.BUSY
                e.code == LOCKED_CODE -> LoginIssue.LOCKED
                e.code in HiLinkProtocol.BAD_CREDENTIAL_CODES -> LoginIssue.WRONG_PASSWORD
                else -> LoginIssue.OTHER
            }
            false
        }

        val status = client.get(HiLinkProtocol.MONITORING_STATUS).flat()
        val signal = if (authed) optional { client.get(HiLinkProtocol.DEVICE_SIGNAL).flat() } else null
        val plmn = optional { client.get(HiLinkProtocol.CURRENT_PLMN).flat() }
        val traffic = optional { client.get(HiLinkProtocol.TRAFFIC).flat() }
        val month = optional { client.get(HiLinkProtocol.MONTH_STATS).flat() }
        val routerStatus = RouterStatus.from(
            status = status,
            signal = signal,
            plmn = plmn,
            traffic = if (traffic == null && month == null) null else TrafficStats.from(traffic, month),
            authed = authed,
            note = note,
        )
        val mode = if (authed) optional { readMode(client, routerStatus.networkType) } else null
        val data = if (authed) optional { readDataSwitch(client) } else null
        return RouterSnapshot(routerStatus.copy(loginIssue = issue, loginCode = code), mode, data)
    }

    private suspend fun readMode(client: HiLinkClient, current: String) =
        NetModeState.from(client.get(HiLinkProtocol.NET_MODE).flat(), current)

    private suspend fun readDataSwitch(client: HiLinkClient) =
        client.get(HiLinkProtocol.DATA_SWITCH)["dataswitch"] == "1"

    /**
     * Sets the network mode and reads back what stuck. The band masks are
     * read first and written back unchanged, as the protocol requires.
     */
    suspend fun setMode(mode: NetworkMode): NetModeState {
        val client = client()
        client.ensureAuth()
        val current = readMode(client, "")
        val result = client.post(
            HiLinkProtocol.NET_MODE,
            HiLinkXml.request(
                "NetworkMode" to mode.value,
                "NetworkBand" to current.networkBand.ifEmpty { DEFAULT_NETWORK_BAND },
                "LTEBand" to current.lteBand.ifEmpty { DEFAULT_LTE_BAND },
            ),
            what = "The router would not change the network mode",
        )
        if (result.text != HiLinkProtocol.OK) throw RouterRejected("The router did not confirm the network mode change.")
        return readMode(client, "")
    }

    /** Turns mobile data on or off, and reads back what the router now reports. */
    suspend fun setDataEnabled(enabled: Boolean): Boolean {
        val client = client()
        client.ensureAuth()
        val result = client.post(
            HiLinkProtocol.DATA_SWITCH,
            HiLinkXml.request("dataswitch" to if (enabled) 1 else 0),
            what = "The router would not change the data switch",
        )
        if (result.text != HiLinkProtocol.OK) throw RouterRejected("The router did not confirm the data switch change.")
        return readDataSwitch(client)
    }

    suspend fun messages(): List<SmsMessage> = client().smsList()
    suspend fun sendSms(number: String, text: String) = client().smsSend(number, text)
    suspend fun markRead(ids: Collection<String>) = client().smsMarkRead(ids)
    suspend fun deleteSms(ids: Collection<String>) = client().smsDelete(ids)
    suspend fun ussdSend(code: String): UssdResult = client().ussdSend(code)

    /** On HiLink a menu reply is another send inside the open session. */
    suspend fun ussdReply(text: String): UssdResult = client().ussdSend(text)
    suspend fun ussdCancel() = client().ussdRelease()

    companion object {
        // glorouter's fallbacks, used only if the router omits its own masks.
        private const val DEFAULT_NETWORK_BAND = "2000000680380"
        private const val DEFAULT_LTE_BAND = "20000800C5"

        /** ERROR_LOGIN_TOO_MANY_TIMES: the account is locked for a while. */
        private const val LOCKED_CODE = "108007"

        fun from(settingsStore: SettingsStore): RouterRepository {
            var demo = false
            return RouterRepository(
                credentialsProvider = {
                    val settings = settingsStore.current()
                    demo = settings.demoMode
                    if (demo) DemoTransport.CREDENTIALS else settings.credentials()
                },
                clientFactory = { credentials ->
                    if (demo) HiLinkClient(credentials, baseClient = DemoTransport.okHttpClient()) else HiLinkClient(credentials)
                },
            )
        }
    }
}
