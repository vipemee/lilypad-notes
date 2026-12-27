package io.github.vipemee.lilypad

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class RetryTest {
    private val waited = ArrayList<Long>()
    private var sent = 0

    /** A server giving [answers] in turn: a status, or an exception. */
    private fun ask(method: String, vararg answers: Any, after: String? = null): Int {
        waited.clear()
        sent = 0
        val server = Interceptor { chain ->
            val answer = answers[minOf(sent++, answers.size - 1)]
            if (answer is Exception) throw answer
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x").code(answer as Int)
                .apply { after?.let { header("Retry-After", it) } }.body("".toResponseBody()).build()
        }
        val client = OkHttpClient.Builder().addInterceptor(Retry { waited.add(it) }).addInterceptor(server).build()
        val body = if (method == "PUT") "x".toRequestBody() else null
        return client.newCall(Request.Builder().url("https://localhost/x").method(method, body).build()).execute().use { it.code }
    }

    @Test fun aThrottlingServerIsGivenTime() {
        assertEquals(201, ask("PUT", 429, 503, 201))
        assertEquals(listOf(2_000L, 4_000L), waited)
        assertEquals(200, ask("GET", 429, 200, after = "7"))
        assertEquals(listOf(7_000L), waited)
    }

    @Test fun notForEver() {
        assertEquals(429, ask("GET", 429))
        assertEquals(Retry.TRIES, sent)
        assertEquals("too long to wait here", 429, ask("GET", 429, after = "600"))
        assertEquals(1, sent)
    }

    @Test fun aChangeThatMayHaveBeenTakenIsNotSentTwice() {
        assertEquals(504, ask("PUT", 504, 201))
        assertThrows(SocketTimeoutException::class.java) { ask("PUT", SocketTimeoutException(), 201) }
        assertEquals(1, sent)
        assertEquals(207, ask("PROPFIND", SocketTimeoutException(), 504, 207))
    }

    @Test fun withoutANetworkNothingIsWaitedFor() {
        assertThrows(UnknownHostException::class.java) { ask("GET", UnknownHostException()) }
        assertEquals(1, sent)
    }
}
