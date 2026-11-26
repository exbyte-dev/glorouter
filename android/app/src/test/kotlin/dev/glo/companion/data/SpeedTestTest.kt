package dev.glo.companion.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpeedTestTest {
    private val server = MockWebServer()
    private val uploads = mutableListOf<Long>()
    private var failDownload = false
    private var stallDownload = false

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "POST") {
                    synchronized(uploads) { uploads += request.bodySize }
                    return MockResponse().setBody("ok")
                }
                val bytes = request.requestUrl!!.queryParameter("bytes")!!.toInt()
                if (failDownload && bytes > 0) return MockResponse().setResponseCode(503)
                if (stallDownload && bytes > 0) return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                return MockResponse().setBody(Buffer().write(ByteArray(bytes)))
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun tester() = HttpSpeedTester(
        SpeedTarget(
            downUrl = server.url("/__down").toString(),
            upUrl = server.url("/__up").toString(),
            downBytes = 2_000_000,
            upBytes = 1_000_000,
        ),
    )

    @Test fun `measures all three and reports each phase`() = runBlocking {
        val phases = mutableListOf<SpeedPhase>()
        val result = tester().run { phase, _, _ -> if (phases.lastOrNull() != phase) phases += phase }
        assertEquals(listOf(SpeedPhase.PING, SpeedPhase.DOWNLOAD, SpeedPhase.UPLOAD), phases)
        assertNotNull(result.pingMs)
        assertTrue(result.downMbps!! > 0)
        assertTrue(result.upMbps!! > 0)
        // A probe, then a run sized from it within [probe, cap].
        assertEquals(2, uploads.size)
        assertEquals(512L * 1024, uploads[0])
        assertTrue(uploads[1] in (512L * 1024)..1_000_000L)
    }

    @Test fun `a failing server is reported as a speed test failure`() = runBlocking {
        failDownload = true
        try {
            tester().run { _, _, _ -> }
            fail("expected SpeedTestFailed")
        } catch (e: SpeedTestFailed) {
            assertTrue(e.message!!.contains("503"))
        }
    }

    @Test fun `cancel aborts a stalled transfer without reporting a failure`() = runBlocking {
        stallDownload = true
        val tester = tester()
        var failure: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                tester.run { _, _, _ -> }
            } catch (e: SpeedTestFailed) {
                failure = e
            }
        }
        // Let it reach the stalled download, then stop it the way the UI does.
        while (server.requestCount < 5) kotlinx.coroutines.delay(10)
        job.cancel()
        tester.cancel()
        withTimeout(5_000) { job.join() }
        assertEquals(null, failure)
    }

    @Test fun `mbps rounds to one place`() {
        assertEquals(8.0, HttpSpeedTester.mbps(1_000_000, 1.0), 0.0)
        assertEquals(0.0, HttpSpeedTester.mbps(1_000, 0.0), 0.0)
    }
}
