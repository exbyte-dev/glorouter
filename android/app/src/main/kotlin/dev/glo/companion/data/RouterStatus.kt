package dev.glo.companion.data

import dev.glo.companion.net.HiLinkProtocol
import dev.glo.companion.net.NetworkMode
import kotlin.math.roundToInt

/** How the router describes its data connection (`ConnectionStatus`). */
sealed interface ConnectionState {
    data object Connected : ConnectionState
    data object Connecting : ConnectionState
    data object Disconnected : ConnectionState
    data object Disconnecting : ConnectionState
    data object Unknown : ConnectionState

    /** A code we have no name for. Shown as-is. */
    data class Reported(val raw: String) : ConnectionState

    companion object {
        fun from(raw: String): ConnectionState = when (raw.trim()) {
            HiLinkProtocol.CONN_CONNECTED -> Connected
            HiLinkProtocol.CONN_CONNECTING -> Connecting
            HiLinkProtocol.CONN_DISCONNECTED -> Disconnected
            HiLinkProtocol.CONN_DISCONNECTING -> Disconnecting
            "" -> Unknown
            else -> Reported(raw.trim())
        }
    }
}

/** Live and accumulated traffic, from traffic-statistics and month_statistics. */
data class TrafficStats(
    val downRateBps: Long?,
    val upRateBps: Long?,
    val sessionDown: Long?,
    val sessionUp: Long?,
    val sessionSeconds: Long?,
    val monthDown: Long?,
    val monthUp: Long?,
) {
    companion object {
        fun from(traffic: Map<String, String>?, month: Map<String, String>?) = TrafficStats(
            downRateBps = traffic?.long("CurrentDownloadRate"),
            upRateBps = traffic?.long("CurrentUploadRate"),
            sessionDown = traffic?.long("CurrentDownload"),
            sessionUp = traffic?.long("CurrentUpload"),
            sessionSeconds = traffic?.long("CurrentConnectTime"),
            monthDown = month?.long("CurrentMonthDownload"),
            monthUp = month?.long("CurrentMonthUpload"),
        )

        private fun Map<String, String>.long(key: String) = this[key]?.trim()?.toLongOrNull()
    }
}

/** Why signing in failed, in terms a person can act on. */
enum class LoginIssue { WRONG_PASSWORD, LOCKED, BUSY, OTHER }

/** One poll's worth of router state. */
data class RouterStatus(
    val authed: Boolean,
    /** Why the signed-in readings are missing, when they are. */
    val note: String?,
    val networkType: String,
    val operator: String,
    val reading: SignalReading?,
    val rsrpDbm: Int?,
    val rssiDbm: Int?,
    /** The router's own 0-5 `SignalIcon`. */
    val deviceBars: String,
    val band: String,
    val rsrq: String,
    val snr: String,
    val pci: String,
    val cellId: String,
    val wifiClients: String,
    val connection: ConnectionState,
    val traffic: TrafficStats?,
    /** Set when sign-in failed; the bars still show without it. */
    val loginIssue: LoginIssue? = null,
    /** The router's error code for [loginIssue], for the curious and for bug reports. */
    val loginCode: String? = null,
) {
    val hasService: Boolean get() = !networkType.equals(NO_SERVICE, ignoreCase = true)

    companion object {
        const val NO_SERVICE = "No Service"

        /**
         * [status] is `monitoring/status`, open without a session. [signal] is
         * `device/signal`, which needs one, and carries the dBm figures.
         */
        fun from(
            status: Map<String, String>,
            signal: Map<String, String>?,
            plmn: Map<String, String>?,
            traffic: TrafficStats?,
            authed: Boolean,
            note: String?,
        ): RouterStatus {
            val typeCode = status["CurrentNetworkTypeEx"].orEmpty().ifEmpty { status["CurrentNetworkType"].orEmpty() }
            val networkType = HiLinkProtocol.NETWORK_TYPES[typeCode] ?: typeCode
            val hasService = !networkType.equals(NO_SERVICE, ignoreCase = true)
            val rsrp = signal?.number("rsrp")
            val rssi = signal?.number("rssi")
            val bars = status["SignalIcon"]?.trim()?.toIntOrNull()
                ?: status["SignalStrength"]?.trim()?.toIntOrNull()?.let { (it / 20).coerceIn(0, 5) }
            return RouterStatus(
                authed = authed,
                note = note,
                networkType = networkType,
                operator = plmn?.get("FullName").orEmpty().ifEmpty { plmn?.get("ShortName").orEmpty() },
                // No reading at all without service: the device keeps echoing
                // its last figures, and "Weak" would claim a connection.
                reading = if (hasService) SignalReading.resolve(rsrp, rssi, bars) else null,
                rsrpDbm = rsrp,
                rssiDbm = rssi,
                deviceBars = bars?.toString().orEmpty(),
                band = signal?.get("band").orEmpty(),
                rsrq = signal?.unitless("rsrq").orEmpty(),
                snr = signal?.unitless("sinr").orEmpty(),
                pci = signal?.get("pci").orEmpty(),
                cellId = signal?.get("cell_id").orEmpty(),
                wifiClients = status["CurrentWifiUser"].orEmpty(),
                connection = ConnectionState.from(status["ConnectionStatus"].orEmpty()),
                traffic = traffic,
            )
        }

        private val NUMBER = Regex("""-?\d+(\.\d+)?""")

        /** `"-95dBm"` → -95. HiLink suffixes its units, and some builds write `&gt;=`. */
        private fun Map<String, String>.number(key: String): Int? =
            this[key]?.let { NUMBER.find(it)?.value }?.toDoubleOrNull()?.roundToInt()

        /** `"-11.0dB"` → `"-11.0"`, for display beside our own unit. */
        private fun Map<String, String>.unitless(key: String): String? = this[key]?.let { NUMBER.find(it)?.value }
    }
}

/** The configured network mode, plus the band masks a write must carry back. */
data class NetModeState(
    val configured: NetworkMode?,
    val configuredRaw: String,
    val currentNetwork: String,
    val networkBand: String = "",
    val lteBand: String = "",
) {
    companion object {
        fun from(netMode: Map<String, String>, currentNetwork: String = ""): NetModeState {
            val raw = netMode["NetworkMode"].orEmpty()
            return NetModeState(
                configured = NetworkMode.fromValue(raw),
                configuredRaw = raw,
                currentNetwork = currentNetwork,
                networkBand = netMode["NetworkBand"].orEmpty(),
                lteBand = netMode["LTEBand"].orEmpty(),
            )
        }
    }
}
