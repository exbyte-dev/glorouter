package dev.glo.companion.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit

/**
 * The B311's HiLink API, ported from `GloClient` in glorouter/client.py.
 *
 * Session state is a `SessionID` cookie plus a queue of single-use CSRF tokens:
 * every request spends one from the front, and responses hand back fresh ones
 * in headers. An empty queue is refilled from `SesTokInfo`.
 *
 * Two departures from the Python, both about not getting locked out:
 * - A password the router refuses is never tried again by this client. The
 *   app polls, and retrying a wrong password every few seconds is how an
 *   account gets locked. A new client (saving new credentials) clears it.
 * - When the router says another session is active (108005), logins pause for
 *   [HiLinkProtocol.BUSY_BACKOFF_MS] instead of hammering it.
 *
 * Every call is serialised through one mutex: the token queue is shared state,
 * and the device is a single slow box anyway.
 */
class HiLinkClient(
    val credentials: RouterCredentials,
    baseClient: OkHttpClient = OkHttpClient(),
    timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val http = baseClient.newBuilder()
        .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val mutex = Mutex()
    private var sessionId: String? = null
    private val tokens = ArrayDeque<String>()
    private var authenticated = false
    private var refusedReason: String? = null
    private var refusedCode: String? = null
    private var busyUntil = 0L

    val isAuthenticated: Boolean get() = authenticated

    // --- public API ----------------------------------------------------------

    /** GET an endpoint's `<response>`, re-logging in once on a session error. */
    suspend fun get(path: String, what: String = "The router refused a read"): XmlNode =
        mutex.withLock { call(path, null, what) }

    /** POST an XML body, re-logging in once on a session error. */
    suspend fun post(path: String, body: String, what: String = "The router refused a change"): XmlNode =
        mutex.withLock { call(path, body, what) }

    /** Log in unless already logged in. */
    suspend fun ensureAuth() = mutex.withLock { if (!authenticated) loginUnlocked() }

    // --- plumbing ------------------------------------------------------------

    private suspend fun call(path: String, body: String?, what: String, retried: Boolean = false): XmlNode {
        val root = exchange(path, body)
        if (root.name != "error") return root
        val code = root["code"]
        if (!retried && code in HiLinkProtocol.REAUTH_CODES && credentials.password.isNotEmpty()) {
            authenticated = false
            loginUnlocked()
            return call(path, body, what, retried = true)
        }
        throw HiLinkError(code, what)
    }

    private suspend fun loginUnlocked() {
        refusedReason?.let { throw LoginFailed(it, refusedCode) }
        if (credentials.password.isEmpty()) throw LoginFailed("No router password saved, so there is nothing to log in with.")
        if (clock() < busyUntil) throw RouterBusy()

        refreshTokens()
        val firstNonce = HiLinkAuth.firstNonce()
        val challenge = exchange(
            HiLinkProtocol.CHALLENGE_LOGIN,
            HiLinkXml.request("username" to credentials.username, "firstnonce" to firstNonce, "mode" to 1),
        )
        if (challenge.name == "error") failLogin(challenge["code"])

        val salt = challenge["salt"]
        val iterations = challenge["iterations"].toIntOrNull()
        val serverNonce = challenge["servernonce"]
        if (salt.isEmpty() || iterations == null || serverNonce.isEmpty()) {
            throw LoginFailed("The router answered the login challenge in an unexpected shape.")
        }
        val proof = HiLinkAuth.clientProof(credentials.password, salt, iterations, firstNonce, serverNonce)
        val result = exchange(
            HiLinkProtocol.AUTHENTICATION_LOGIN,
            HiLinkXml.request("clientproof" to proof, "finalnonce" to serverNonce),
        )
        if (result.name == "error") failLogin(result["code"])
        authenticated = true
    }

    private fun failLogin(code: String): Nothing {
        when (code) {
            HiLinkProtocol.ERR_TOO_MANY_SESSIONS -> {
                busyUntil = clock() + HiLinkProtocol.BUSY_BACKOFF_MS
                throw RouterBusy()
            }
            in HiLinkProtocol.BAD_CREDENTIAL_CODES -> {
                val reason = "The router rejected the username or password (error $code). " +
                    "Check them in Settings; the app will not try again until they are saved."
                refusedReason = reason
                refusedCode = code
                throw LoginFailed(reason, code)
            }
            else -> throw LoginFailed("The router refused the login (error $code).", code)
        }
    }

    private suspend fun refreshTokens() {
        val info = exchange(HiLinkProtocol.SES_TOK_INFO, null, spendToken = false)
        info["SesInfo"].takeIf { it.isNotEmpty() }?.let { sessionId = it.removePrefix("SessionID=") }
        tokens.clear()
        info["TokInfo"].split('#').filter { it.isNotEmpty() }.forEach { tokens.addLast(it) }
    }

    private suspend fun exchange(path: String, body: String?, spendToken: Boolean = true): XmlNode {
        if (spendToken && tokens.isEmpty()) refreshTokens()
        val builder = Request.Builder()
            .url(credentials.baseUrl + path)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", credentials.baseUrl + "/html/index.html")
        sessionId?.let { builder.header("Cookie", "${HiLinkProtocol.SESSION_COOKIE}=$it") }
        if (spendToken) tokens.removeFirstOrNull()?.let { builder.header(HiLinkProtocol.TOKEN_HEADER, it) }
        if (body != null) builder.post(body.toRequestBody(XML)) else builder.get()

        val text = withContext(Dispatchers.IO) {
            try {
                http.newCall(builder.build()).execute().use { response ->
                    absorb(response)
                    response.body?.string().orEmpty()
                }
            } catch (e: UnknownServiceException) {
                throw CleartextBlocked(credentials.host)
            } catch (e: IOException) {
                throw RouterUnreachable("Could not reach the router at ${credentials.host}.")
            }
        }
        return HiLinkXml.parse(text) ?: throw RouterUnreachable(
            "The router sent back something that was not a valid response. " +
                "Check that ${credentials.host} is really the router's address.",
        )
    }

    /** Takes the fresh tokens and any new session cookie off a response. */
    private fun absorb(response: Response) {
        for (name in HiLinkProtocol.TOKEN_RESPONSE_HEADERS) {
            response.headers(name).forEach { value ->
                value.split('#').filter { it.isNotEmpty() }.forEach { tokens.addLast(it) }
            }
        }
        response.headers("Set-Cookie").forEach { cookie ->
            val pair = cookie.substringBefore(';').trim()
            if (pair.startsWith("${HiLinkProtocol.SESSION_COOKIE}=")) {
                sessionId = pair.substringAfter('=')
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 8L
        private val XML = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    }
}
