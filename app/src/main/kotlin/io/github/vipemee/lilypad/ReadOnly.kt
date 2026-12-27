package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.TooLarge
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.IOException

/**
 * This version changes nothing on the server: the client the account's files are reached with only lets
 * requests that read go out. It stands behind the read-only notes folder declared to pond-kit, and covers
 * everything else too. It also refuses files too big to be held in memory.
 */
class ReadOnly(private val maxBytes: () -> Long) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val method = chain.request().method
        if (method !in READS) throw IOException("read-only: $method refused")
        val response = chain.proceed(chain.request())
        val body = response.body
        if (method != "GET" || body == null) return response
        val max = maxBytes()
        if (body.contentLength() > max) {
            response.close()
            throw TooLarge()
        }
        return response.newBuilder().body(Limited(body.source(), max).buffer().asResponseBody(body.contentType(), body.contentLength())).build()
    }

    /** For a server that does not say the size beforehand. */
    private class Limited(source: Source, private val max: Long) : ForwardingSource(source) {
        private var total = 0L
        override fun read(sink: Buffer, byteCount: Long): Long {
            val n = super.read(sink, byteCount)
            if (n > 0) total += n
            if (total > max) throw TooLarge()
            return n
        }
    }

    companion object {
        private val READS = setOf("GET", "HEAD", "PROPFIND")

        fun client(maxBytes: () -> Long, base: OkHttpClient = OkHttpClient()): OkHttpClient =
            base.newBuilder().addInterceptor(ReadOnly(maxBytes)).build()
    }
}
