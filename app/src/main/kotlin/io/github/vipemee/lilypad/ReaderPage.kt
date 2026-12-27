package io.github.vipemee.lilypad

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import io.github.vipemee.lilypad.core.Paths
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * What answers the read view. The page lives at an address that exists nowhere: every request it makes is
 * answered here, from the app's assets or the copy of the notes, so that none reaches the network.
 */
class ReaderPage(private val context: Context, private val library: Library, private val folder: String) {
    /** Web images the user asked for. */
    private val web = ConcurrentHashMap<String, Pair<String, ByteArray>>()

    fun add(key: String, type: String, data: ByteArray) {
        web[key] = type to data
    }

    /** The file of the notes folder a link of this note names, or null. */
    fun resolve(link: String): String? = Paths.candidates(folder, link).firstOrNull { library.isFile(it) }

    fun resolveWiki(name: String): String? = Paths.wiki(folder, name, library.files())

    /** Null only for "data:" addresses, which hold their own content. */
    fun respond(url: Uri): WebResourceResponse? {
        if (url.scheme == "data") return null
        if (url.scheme != "https" || url.host != HOST) return missing()
        val path = url.path.orEmpty()
        return when {
            path.startsWith("/reader/") -> asset(path.removePrefix("/"))
            path == "/file" -> file(url)
            path.startsWith("/web/") -> web[path.removePrefix("/web/")]?.let { reply(it.first, ByteArrayInputStream(it.second)) } ?: missing()
            else -> missing()
        }
    }

    private fun asset(path: String): WebResourceResponse {
        if (path.split('/').any { !Paths.isSafeName(it) }) return missing()
        val stream = runCatching { context.assets.open(path) }.getOrNull() ?: return missing()
        return reply(type(path), stream)
    }

    private fun file(url: Uri): WebResourceResponse {
        val path = url.getQueryParameter("p")?.let { resolve(it) }
            ?: url.getQueryParameter("w")?.let { resolveWiki(it) }
            ?: return missing()
        val file = library.fetch(path) ?: return missing()
        return reply(type(path), file.inputStream())
    }

    private fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", HEADERS, ByteArrayInputStream(ByteArray(0)))

    private fun reply(type: String, data: InputStream) = WebResourceResponse(type, "utf-8", 200, "OK", HEADERS, data)

    companion object {
        const val HOST = "lilypad.invalid"
        const val URL = "https://$HOST/reader/index.html"

        /** The same as in the page itself. */
        const val POLICY = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; " +
            "font-src 'self' data:; connect-src 'none'; frame-src 'none'; form-action 'none'; base-uri 'none'"

        private val HEADERS = mapOf("Content-Security-Policy" to POLICY, "X-Content-Type-Options" to "nosniff")

        fun type(path: String) = when (path.substringAfterLast('.', "").lowercase()) {
            "html" -> "text/html"
            "js" -> "text/javascript"
            "css" -> "text/css"
            "woff2" -> "font/woff2"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "avif" -> "image/avif"
            "heic" -> "image/heic"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
