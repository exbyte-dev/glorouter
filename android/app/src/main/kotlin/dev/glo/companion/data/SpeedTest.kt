package dev.glo.companion.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

enum class SpeedPhase { PING, DOWNLOAD, UPLOAD }

data class SpeedResult(
    val pingMs: Int? = null,
    val downMbps: Double? = null,
    val upMbps: Double? = null,
)

class SpeedTestFailed(message: String) : Exception(message)

/** Where the test aims, ported from SpeedtestConfig in zlt/config.py. */
data class SpeedTarget(
    val downUrl: String = "https://speed.cloudflare.com/__down",
    val upUrl: String = "https://speed.cloudflare.com/__up",
    val downBytes: Long = 25_000_000,
    val upBytes: Long = 8_000_000,
) {
    val hostLabel: String get() = downUrl.substringAfter("://").substringBefore('/')
}

interface SpeedTester {
    /**
     * Runs ping, download and upload in turn. [onProgress] is called with the
     * phase underway and, during transfers, a live Mbps figure.
     */
    suspend fun run(onProgress: (SpeedPhase, SpeedResult, live: Double?) -> Unit): SpeedResult

    /** Aborts any transfer in flight. Cancelling the coroutine alone does not. */
    fun cancel() {}
}

/**
 * The speed test, ported from the web dashboard's speed.js.
 *
 * This is the one thing in the app that talks to something other than the
 * router, and it only ever does so when the Run button is pressed. It goes
 * over HTTPS, which the network security config permits, so no cleartext rule
 * is widened for it. It measures this phone's path to the internet — through
 * the router when the phone is on the router's Wi-Fi.
 *
 * Both directions are time-boxed rather than fixed-size, for the same reason
 * the web version gives: a payload that takes 2s on a good LTE cell takes
 * minutes on a bad one.
 */
class HttpSpeedTester(
    private val target: SpeedTarget = SpeedTarget(),
    baseClient: OkHttpClient = OkHttpClient(),
) : SpeedTester {

    // Its own dispatcher, so cancel() can abort every transfer this tester
    // started without touching anything else that shares the base client.
    private val http = baseClient.newBuilder()
        .dispatcher(okhttp3.Dispatcher())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun run(onProgress: (SpeedPhase, SpeedResult, Double?) -> Unit): SpeedResult =
        withContext(Dispatchers.IO) {
            var result = SpeedResult()
            onProgress(SpeedPhase.PING, result, null)
            result = result.copy(pingMs = ping())
            onProgress(SpeedPhase.DOWNLOAD, result, null)
            val current = result
            result = result.copy(downMbps = download { onProgress(SpeedPhase.DOWNLOAD, current, it) })
            onProgress(SpeedPhase.UPLOAD, result, null)
            result = result.copy(upMbps = upload())
            result
        }

    private fun sized(url: String, bytes: Long) = url + (if ('?' in url) '&' else '?') + "bytes=$bytes"

    private suspend fun ping(): Int {
        var best = Long.MAX_VALUE
        repeat(PING_SAMPLES) {
            coroutineContext.ensureActive()
            val started = System.nanoTime()
            call(Request.Builder().url(sized(target.downUrl, 0)).build()) { it.body?.bytes() }
            best = minOf(best, System.nanoTime() - started)
        }
        // Best of N: the floor is the honest round trip, the rest is jitter.
        return (best / 1_000_000.0).roundToInt()
    }

    private suspend fun download(onLive: (Double) -> Unit): Double {
        val started = System.nanoTime()
        var got = 0L
        var painted = started
        val context = coroutineContext
        call(Request.Builder().url(sized(target.downUrl, target.downBytes)).build()) { response ->
            val source = response.body?.source() ?: throw SpeedTestFailed("The download returned no data.")
            val buffer = ByteArray(64 * 1024)
            val stream = source.inputStream()
            while (true) {
                context.ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                got += read
                val now = System.nanoTime()
                if (seconds(started, now) >= DOWN_CAP_SECONDS) break // enough to measure with
                if (now - painted > 200_000_000L) {
                    painted = now
                    onLive(mbps(got, seconds(started, now)))
                }
            }
        }
        return mbps(got, seconds(started, System.nanoTime()))
    }

    private suspend fun upload(): Double {
        val floor = minOf(UP_PROBE_BYTES, target.upBytes)
        val probe = post(floor)
        val rate = if (probe.second > 0) probe.first / probe.second else 0.0
        val size = (rate * TARGET_SECONDS).toLong().coerceIn(floor, target.upBytes)
        val run = post(size)
        return mbps(run.first.toLong(), run.second)
    }

    /** Returns (bytes, seconds). */
    private suspend fun post(bytes: Long): Pair<Double, Double> {
        coroutineContext.ensureActive()
        val body = ByteArray(bytes.toInt()).toRequestBody(OCTET)
        val started = System.nanoTime()
        call(Request.Builder().url(target.upUrl).post(body).build()) { it.body?.bytes() }
        return bytes.toDouble() to seconds(started, System.nanoTime())
    }

    override fun cancel() = http.dispatcher.cancelAll()

    private suspend fun <T> call(request: Request, read: (okhttp3.Response) -> T): T = try {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw SpeedTestFailed("${target.hostLabel} answered ${response.code}.")
            }
            read(response)
        }
    } catch (e: IOException) {
        // A transfer aborted by Stop surfaces as an IOException; that is a
        // cancellation, not a network fault, and must not be reported as one.
        coroutineContext.ensureActive()
        throw SpeedTestFailed("Could not reach ${target.hostLabel}. Is the router online?")
    }

    private fun seconds(from: Long, to: Long) = (to - from) / 1e9

    companion object {
        const val TARGET_SECONDS = 5.0
        const val DOWN_CAP_SECONDS = 8.0
        const val UP_PROBE_BYTES = 512L * 1024
        const val PING_SAMPLES = 4
        private val OCTET = "application/octet-stream".toMediaType()

        fun mbps(bytes: Long, seconds: Double): Double =
            if (seconds > 0) (bytes * 8 / seconds / 1e6).let { (it * 10).roundToInt() / 10.0 } else 0.0
    }
}

/**
 * Demo mode's speed test: plausible figures, animated like a real run, and no
 * network traffic at all — demo mode promises none.
 */
class DemoSpeedTester : SpeedTester {
    override suspend fun run(onProgress: (SpeedPhase, SpeedResult, Double?) -> Unit): SpeedResult {
        var result = SpeedResult()
        onProgress(SpeedPhase.PING, result, null)
        delay(600)
        result = result.copy(pingMs = 38)
        for (step in 1..12) {
            onProgress(SpeedPhase.DOWNLOAD, result, 24.6 * step / 12 + (step % 3) * 0.7)
            delay(150)
        }
        result = result.copy(downMbps = 24.6)
        for (step in 1..8) {
            onProgress(SpeedPhase.UPLOAD, result, null)
            delay(150)
        }
        result = result.copy(upMbps = 8.3)
        return result
    }
}
