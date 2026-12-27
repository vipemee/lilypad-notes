package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.TooLarge
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

/**
 * Tries a request again when the server asks to slow down or is briefly away, waiting as long as it says
 * (Retry-After) or a little longer each time. A change is only sent again when the server says it did not take
 * it (429, 503); a reading also after a timeout or a gateway error.
 */
class Retry(private val pause: (Long) -> Unit = { Thread.sleep(it) }) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val reading = request.method in READS
        var wait = FIRST_MS
        for (attempt in 1 until TRIES) {
            try {
                val response = chain.proceed(request)
                val again = response.code == 429 || response.code == 503 || reading && (response.code == 502 || response.code == 504)
                if (!again) return response
                val asked = response.header("Retry-After")?.trim()?.toLongOrNull()?.times(1000)
                // Too long to wait here: the next sync comes back to it.
                if (asked != null && asked > MOST_MS) return response
                response.close()
                AppLog.write("http", "${request.method} -> ${response.code}, again")
                pause(maxOf(asked ?: wait, 0))
            } catch (e: IOException) {
                if (!reading || e is TooLarge || e is UnknownHostException || e is ConnectException || chain.call().isCanceled()) throw e
                AppLog.write("http", "${request.method} -> ${e.javaClass.simpleName}, again")
                pause(wait)
            }
            wait *= 2
        }
        return chain.proceed(request)
    }

    companion object {
        const val TRIES = 4
        private const val FIRST_MS = 2_000L
        private const val MOST_MS = 60_000L
        private val READS = setOf("GET", "HEAD", "PROPFIND")
    }
}
