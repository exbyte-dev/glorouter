package dev.glo.companion.net

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/**
 * A scripted HiLink router. Endpoint paths are spelled out rather than taken
 * from [HiLinkProtocol], so renaming a constant breaks a test instead of
 * quietly moving both sides.
 */
class HiLinkMock : AutoCloseable {
    private val server = MockWebServer()

    /** path -> successive bodies; the last one repeats. */
    private val answers = mutableMapOf<String, ArrayDeque<String>>()
    val requests = mutableListOf<RecordedRequest>()
    var tokenCounter = 0

    init {
        answer("/api/webserver/SesTokInfo", "<response><SesInfo>SessionID=sess1</SesInfo><TokInfo>t1#t2#t3</TokInfo></response>")
        answer("/api/user/challenge_login", "<response><salt>00ff</salt><iterations>2</iterations><servernonce>srv</servernonce></response>")
        answer("/api/user/authentication_login", "<response><serversignature>x</serversignature></response>")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val queue = answers[request.path!!.substringBefore('?')]
                val body = when {
                    queue == null -> "<error><code>100002</code></error>"
                    queue.size > 1 -> queue.removeFirst()
                    else -> queue.first()
                }
                tokenCounter++
                return MockResponse().setBody(body)
                    .addHeader("__RequestVerificationTokenOne", "fresh$tokenCounter")
            }
        }
        server.start()
    }

    fun answer(path: String, vararg bodies: String) {
        answers[path] = ArrayDeque(bodies.toList())
    }

    fun count(path: String) = requests.count { it.path!!.startsWith(path) }
    fun bodies(path: String) = requests.filter { it.path!!.startsWith(path) }.map { it.body.clone().readUtf8() }

    fun client(password: String = "pw", clock: () -> Long = { 0L }) =
        HiLinkClient(RouterCredentials("${server.hostName}:${server.port}", "admin", password), timeoutSeconds = 5, clock = clock)

    override fun close() = server.shutdown()
}
