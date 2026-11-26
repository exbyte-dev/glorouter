package dev.glo.companion.net

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * A stand-in B311, served entirely in-process, so the app can be seen working
 * without the hardware and without any network traffic.
 *
 * It answers at the HTTP layer through [HiLinkClient]'s `baseClient`, so the
 * token queue, the SCRAM handshake, the XML parsing and everything above them
 * run exactly as they do against the real router. It does not check the
 * client proof — there is no password to check it against — but it does make
 * the client go through every step.
 */
class DemoTransport : Interceptor {

    private var loggedIn = false
    private var statusReads = 0
    private var mode = NetworkMode.AUTO.value
    private var dataOn = true
    private var ussdReply: String? = null
    private var nextIndex = 40_050

    private data class Sms(val index: Int, val phone: String, val text: String, val date: String, var unread: Boolean, val sent: Boolean)

    private val messages = mutableListOf(
        Sms(40_044, "Glo", "Your data plan renews tomorrow. Dial *127*0# to check your balance.", "2026-11-26 09:41:10", true, false),
        Sms(40_043, "+2348051234567", "Running 10 mins late, see you at the gate.", "2026-11-25 18:02:44", true, false),
        Sms(40_042, "Bank", "Your OTP is 482913. It expires in 10 minutes.", "2026-11-24 12:15:03", false, false),
        Sms(40_041, "+2348059876543", "Thanks! Got it.", "2026-11-22 20:30:51", false, true),
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = handle(request.url.encodedPath, request.bodyText())
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("__RequestVerificationTokenOne", "demo-token-${statusReads}a")
            .header("__RequestVerificationTokenTwo", "demo-token-${statusReads}b")
            .body(body.toResponseBody(XML))
            .build()
    }

    private fun Request.bodyText(): String {
        val buffer = okio.Buffer()
        body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun tag(xml: String, name: String): String =
        Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1).orEmpty()

    private fun response(vararg fields: Pair<String, Any>) =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><response>" +
            fields.joinToString("") { (k, v) -> "<$k>${HiLinkXml.escape(v.toString())}</$k>" } + "</response>"

    private val ok = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><response>OK</response>"
    private fun error(code: String) = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><error><code>$code</code><message></message></error>"

    /** Gentle wobble so the walk test has something to draw. First read is exact. */
    private fun wobble(base: Int): Int = base + JITTER[(statusReads - 1).coerceAtLeast(0) % JITTER.size]

    private fun handle(path: String, body: String): String = when (path) {
        HiLinkProtocol.SES_TOK_INFO -> response(
            "SesInfo" to "demo-session",
            "TokInfo" to (1..8).joinToString("#") { "demo-token-$it" },
        )
        HiLinkProtocol.CHALLENGE_LOGIN -> response(
            "salt" to "dc3bd028c18a7ba26ad3086bc4bb0c7e3406a8141f32d57044a3f7234f1ccd9e",
            "iterations" to 100,
            "servernonce" to tag(body, "firstnonce") + "DemoServerNonce",
        )
        HiLinkProtocol.AUTHENTICATION_LOGIN -> {
            loggedIn = true
            response("serversignature" to "demo")
        }
        HiLinkProtocol.MONITORING_STATUS -> {
            statusReads++
            response(
                "ConnectionStatus" to if (dataOn) HiLinkProtocol.CONN_CONNECTED else HiLinkProtocol.CONN_DISCONNECTED,
                "SignalIcon" to 4, "maxsignal" to 5, "CurrentNetworkTypeEx" to "101",
                "CurrentWifiUser" to 3, "PrimaryDns" to "10.0.0.1", "SecondaryDns" to "10.0.0.2",
            )
        }
        HiLinkProtocol.DEVICE_SIGNAL -> if (!loggedIn) error(HiLinkProtocol.ERR_NO_RIGHTS) else response(
            "rsrp" to "${wobble(-88)}dBm", "rsrq" to "-10.0dB", "rssi" to "${wobble(-61)}dBm",
            "sinr" to "13dB", "pci" to 211, "cell_id" to "21590529", "band" to 3,
        )
        HiLinkProtocol.TRAFFIC -> response(
            "CurrentDownloadRate" to 182_000 + statusReads * 917 % 40_000, "CurrentUploadRate" to 24_500,
            "CurrentDownload" to 1_482_000_000L, "CurrentUpload" to 96_400_000L, "CurrentConnectTime" to 18_422,
        )
        HiLinkProtocol.MONTH_STATS -> response("CurrentMonthDownload" to 38_250_000_000L, "CurrentMonthUpload" to 2_140_000_000L)
        HiLinkProtocol.CURRENT_PLMN -> response("FullName" to "glo", "ShortName" to "glo", "Numeric" to "62150")
        HiLinkProtocol.NET_MODE -> when {
            !loggedIn -> error(HiLinkProtocol.ERR_NO_RIGHTS)
            body.isEmpty() -> response("NetworkMode" to mode, "NetworkBand" to "3FFFFFFF", "LTEBand" to "20000800C5")
            else -> {
                val requested = tag(body, "NetworkMode")
                if (NetworkMode.fromValue(requested) == null) error("100005") else { mode = requested; ok }
            }
        }
        HiLinkProtocol.DATA_SWITCH -> when {
            !loggedIn -> error(HiLinkProtocol.ERR_NO_RIGHTS)
            body.isEmpty() -> response("dataswitch" to if (dataOn) 1 else 0)
            else -> { dataOn = tag(body, "dataswitch") == "1"; ok }
        }
        HiLinkProtocol.SMS_LIST -> if (!loggedIn) error(HiLinkProtocol.ERR_NO_RIGHTS) else {
            val sent = tag(body, "BoxType") == "2"
            val rows = messages.filter { it.sent == sent }.joinToString("") { m ->
                "<Message><Smstat>${if (m.unread) 0 else 1}</Smstat><Index>${m.index}</Index>" +
                    "<Phone>${HiLinkXml.escape(m.phone)}</Phone><Content>${HiLinkXml.escape(m.text)}</Content>" +
                    "<Date>${m.date}</Date></Message>"
            }
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><response><Count>${rows.length}</Count><Messages>$rows</Messages></response>"
        }
        HiLinkProtocol.SMS_SEND -> {
            val text = HiLinkText.unescape(tag(body, "Content"))
            messages.add(0, Sms(nextIndex++, HiLinkText.unescape(tag(body, "Phone")), text, tag(body, "Date"), false, true))
            ok
        }
        HiLinkProtocol.SMS_SET_READ -> {
            val index = tag(body, "Index").toIntOrNull()
            messages.filter { it.index == index }.forEach { it.unread = false }
            ok
        }
        HiLinkProtocol.SMS_DELETE -> {
            val index = tag(body, "Index").toIntOrNull()
            messages.removeAll { it.index == index }
            ok
        }
        HiLinkProtocol.USSD_SEND -> {
            val code = tag(body, "content").trim()
            ussdReply = when {
                code.startsWith("*310") || code.startsWith("*127*0") ->
                    "Your balance is N1,250.00. Data: 3.2GB, valid until 30/11/2026."
                code == "1" -> "You have 3.2GB left, valid until 30/11/2026."
                code == "2" -> "Buy data\n1. 1GB for 7 days\n2. 5GB for 30 days\n0. Back"
                code.startsWith("*") -> "Demo menu\n1. Check data balance\n2. Buy data\n3. Exit"
                else -> "Thank you. Goodbye."
            }
            ok
        }
        HiLinkProtocol.USSD_GET -> ussdReply?.let { response("content" to it) } ?: error(HiLinkProtocol.ERR_USSD_IN_PROGRESS)
        HiLinkProtocol.USSD_RELEASE -> { ussdReply = null; ok }
        else -> error("100002")
    }

    companion object {
        private val XML = "text/html; charset=UTF-8".toMediaType()
        private val JITTER = intArrayOf(0, -1, 1, -2, 0, 2, 1, -1, 0, -2)

        /** Never reaches the network, but has to pass HostValidation. */
        val CREDENTIALS = RouterCredentials(host = "192.168.8.1", username = "admin", password = "demo")

        fun okHttpClient(): OkHttpClient = OkHttpClient.Builder().addInterceptor(DemoTransport()).build()
    }
}
