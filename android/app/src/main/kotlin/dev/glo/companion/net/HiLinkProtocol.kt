package dev.glo.companion.net

/**
 * Everything device-specific about the Huawei HiLink API, ported from
 * glorouter/client.py and docs/protocol.md. Different firmware should need
 * changes here and nowhere else.
 */
object HiLinkProtocol {
    const val SES_TOK_INFO = "/api/webserver/SesTokInfo"
    const val CHALLENGE_LOGIN = "/api/user/challenge_login"
    const val AUTHENTICATION_LOGIN = "/api/user/authentication_login"

    const val MONITORING_STATUS = "/api/monitoring/status"
    const val TRAFFIC = "/api/monitoring/traffic-statistics"
    const val MONTH_STATS = "/api/monitoring/month_statistics"
    const val CURRENT_PLMN = "/api/net/current-plmn"
    /** Standard HiLink signal detail. Not exercised by glorouter: best effort. */
    const val DEVICE_SIGNAL = "/api/device/signal"
    const val NET_MODE = "/api/net/net-mode"
    const val DATA_SWITCH = "/api/dialup/mobile-dataswitch"

    const val SMS_LIST = "/api/sms/sms-list"
    const val SMS_SEND = "/api/sms/send-sms"
    const val SMS_DELETE = "/api/sms/delete-sms"
    const val SMS_SET_READ = "/api/sms/set-read"

    const val USSD_SEND = "/api/ussd/send"
    const val USSD_GET = "/api/ussd/get"
    const val USSD_RELEASE = "/api/ussd/release"

    const val TOKEN_HEADER = "__RequestVerificationToken"
    val TOKEN_RESPONSE_HEADERS = listOf(
        "__requestverificationtokenone", "__requestverificationtokentwo", "__requestverificationtoken",
    )
    const val SESSION_COOKIE = "SessionID"

    /** A write that worked answers `<response>OK</response>`. */
    const val OK = "OK"

    // Error codes, from the protocol notes' reference table.
    const val ERR_NO_RIGHTS = "100003"
    const val ERR_TOO_MANY_SESSIONS = "108005"
    const val ERR_USSD_IN_PROGRESS = "111019"

    /** Session or token problems: log in again once and retry. */
    val REAUTH_CODES = setOf(ERR_NO_RIGHTS, "125001", "125002", "125003")

    /**
     * Credentials refused. Never retried automatically: Huawei firmware locks
     * the admin account after repeated failures, and a poll loop retrying a
     * wrong password would walk straight into that.
     */
    val BAD_CREDENTIAL_CODES = setOf("108001", "108002", "108006", "108007")

    /** How long to leave the router alone after it says someone else is logged in. */
    const val BUSY_BACKOFF_MS = 30_000L

    /** `ConnectionStatus` values. */
    const val CONN_CONNECTING = "900"
    const val CONN_CONNECTED = "901"
    const val CONN_DISCONNECTED = "902"
    const val CONN_DISCONNECTING = "903"

    /** `Smstat` 0 is unread. */
    const val SMS_UNREAD = "0"
    const val SMS_PAGE_SIZE = 50

    /** `CurrentNetworkTypeEx` to a name. Unknown codes are shown as-is. */
    val NETWORK_TYPES = mapOf(
        "0" to "No Service", "1" to "GSM", "2" to "GPRS", "3" to "EDGE",
        "41" to "WCDMA", "42" to "HSDPA", "43" to "HSUPA", "44" to "HSPA", "45" to "HSPA+",
        "46" to "DC-HSPA+", "61" to "TD-SCDMA", "101" to "LTE", "1011" to "LTE+",
    )
}

/**
 * `NetworkMode` values, from BEARER_MAP in glorouter/client.py. Writing one
 * must carry the existing `NetworkBand` and `LTEBand` along unchanged.
 */
enum class NetworkMode(val value: String, val label: String, val shortLabel: String) {
    AUTO("00", "Automatic", "Auto"),
    LTE_ONLY("03", "4G only", "4G"),
    LTE_3G("0302", "4G and 3G", "4G/3G"),
    WCDMA_ONLY("02", "3G only", "3G"),
    GSM_ONLY("01", "2G only", "2G");

    companion object {
        fun fromValue(value: String): NetworkMode? = entries.firstOrNull { it.value == value }
    }
}

data class RouterCredentials(val host: String, val username: String, val password: String) {
    val baseUrl: String get() = "http://$host"
}

open class RouterException(message: String) : Exception(message)

class RouterUnreachable(message: String) : RouterException(message)

class CleartextBlocked(val host: String) : RouterException(
    "Android blocked the connection to $host because it is not in the app's list of permitted local addresses.",
)

/** [code] is the router's own error code, when it gave one. */
open class LoginFailed(message: String, val code: String? = null) : RouterException(message)

/** Someone else holds the router's one admin session, usually a browser tab. */
class RouterBusy : LoginFailed(
    "Someone else is signed in to the router, probably in a web browser. The router allows " +
        "one at a time: sign out there or close that tab, and this app will connect again.",
    HiLinkProtocol.ERR_TOO_MANY_SESSIONS,
)

/** The router answered with an `<error>` this client does not handle itself. */
class HiLinkError(val code: String, what: String) : RouterException("$what (router error $code).")

class RouterRejected(message: String) : RouterException(message)
class SmsFailed(message: String) : RouterException(message)
class UssdFailed(message: String) : RouterException(message)
