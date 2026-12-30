package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.TooLarge
import io.github.vipemee.pond.Confinement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.IOException

/**
 * The last word on what leaves the phone, behind pond-kit's own confinement. Reading is free. Changes go to
 * the app's folder, into group folders shared with this account (which pond-kit limits to the groups joined),
 * and to the notes folder only when writing is allowed there. Nothing is ever deleted in the
 * notes folder or in the app's trash. Files too big to be held in memory are refused.
 */
class Guard(
    private val root: String,
    /** The notes folder when it may be changed, else null. Asked at each request: it is a setting. */
    private val writable: () -> String?,
    private val maxBytes: () -> Long,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val method = request.method
        if (method !in READS && !allowed(request)) throw IOException("refused: $method")
        val response = chain.proceed(request)
        val body = response.body
        if (method != "GET" || body == null) return response
        val max = maxBytes()
        if (body.contentLength() > max) {
            response.close()
            throw TooLarge()
        }
        return response.newBuilder().body(Limited(body.source(), max).buffer().asResponseBody(body.contentType(), body.contentLength())).build()
    }

    /** The path below the account's files, or null for another address. */
    private fun path(url: HttpUrl): List<String>? {
        val segs = url.pathSegments
        val dav = segs.indexOf("dav")
        if (dav < 0 || segs.getOrNull(dav + 1) != "files" || segs.size <= dav + 3) return null
        return segs.drop(dav + 3).dropLastWhile { it.isEmpty() }
            .takeIf { path -> path.none { it.isEmpty() || it == "." || it == ".." || '/' in it || '\\' in it } }
    }

    private fun inRoot(path: List<String>) = path.firstOrNull() == root

    private fun inNotes(path: List<String>): Boolean {
        val folder = writable()?.split('/') ?: return false
        return path.size >= folder.size && path.subList(0, folder.size) == folder
    }

    /** Inside a group folder, wherever the share of another account put it. */
    private fun inGroup(path: List<String>) = path.dropLast(1).any { Confinement.groupIdOf(it) == it.substringBefore(' ') }

    /** A group folder just received, at the top of the files, going as a whole into the app's folder under its own id. */
    private fun intoRoot(from: List<String>, to: List<String>) =
        from.size == 1 && to.size == 2 && to[0] == root && Confinement.groupIdOf(to[1]) == to[1] && Confinement.groupIdOf(from[0]) == to[1]

    private fun allowed(request: Request): Boolean {
        // Group folders are shared and unshared here; pond-kit limits which.
        if ("files_sharing" in request.url.pathSegments) return request.method == "POST" || request.method == "DELETE"
        val path = path(request.url)?.takeIf { it.isNotEmpty() } ?: return false
        return when (request.method) {
            "PUT", "MKCOL" -> inRoot(path) || inNotes(path) || inGroup(path)
            "MOVE" -> {
                val to = request.header("Destination")?.toHttpUrlOrNull()?.let { path(it) } ?: return false
                ((inRoot(path) || inNotes(path)) && (inRoot(to) || inNotes(to)) || intoRoot(path, to)) && request.header("Overwrite") == "F"
            }
            // Only the app's own files of a group; never a whole app folder, nor the trash.
            "DELETE" -> !inNotes(path) && (inRoot(path) && path.size > 1 && path[1] != TRASH || !inRoot(path) && inGroup(path))
            else -> false
        }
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
        const val TRASH = "trash"
        private val READS = setOf("GET", "HEAD", "PROPFIND")

        fun client(guard: Guard, base: OkHttpClient = OkHttpClient()): OkHttpClient = base.newBuilder().addInterceptor(guard).build()
    }
}
