package io.github.vipemee.lilypad.core

import java.io.ByteArrayOutputStream

/**
 * Paths relative to the notes folder ("sub/My note.md"), "" being the folder itself. Every path that comes
 * from the server or from a note goes through here: nothing may lead outside the notes folder.
 */
object Paths {
    fun isSafeName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.code < 32 }

    /** Hidden files and folders (".obsidian", ".git") are ignored. */
    fun isHidden(name: String) = name.startsWith(".")

    fun join(folder: String, name: String) = if (folder.isEmpty()) name else "$folder/$name"
    fun parent(path: String) = path.substringBeforeLast('/', "")
    fun name(path: String) = path.substringAfterLast('/')

    /** Whether [path] is [folder] or in it, at any depth. */
    fun within(path: String, folder: String) = path == folder || path.startsWith("$folder/")

    /** [path], which is [from] or in it, once that folder is at [to]. */
    fun rehome(path: String, from: String, to: String) = to + path.removePrefix(from)

    fun isNote(path: String) = name(path).let { it.length > 3 && it.endsWith(".md", ignoreCase = true) }

    /** The title shown: the file name, without ".md". */
    fun title(path: String) = name(path).let { if (isNote(path)) it.dropLast(3) else it }

    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]+:")

    /** A link with a scheme (http:, mailto:, data:...): not a file of the notes folder. */
    fun isExternal(link: String) = SCHEME.containsMatchIn(link.trim())

    /**
     * The path [link], written in a note of [folder], points to; null when it leaves the notes folder or is
     * not a file link. A leading "/" means from the notes folder. "%20" and the like are decoded unless
     * [decode] is false, for a file whose name really holds such a sequence.
     */
    fun resolve(folder: String, link: String, decode: Boolean = true): String? {
        var target = link.trim()
        if (target.startsWith("<") && target.endsWith(">")) target = target.drop(1).dropLast(1)
        if (isExternal(target) || target.startsWith("//")) return null
        target = target.substringBefore('#').substringBefore('?')
        if (decode) target = percentDecode(target)
        if (target.isEmpty()) return null
        val out = ArrayList<String>()
        if (!target.startsWith("/") && folder.isNotEmpty()) out.addAll(folder.split('/'))
        for (part in target.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (out.isEmpty()) return null else out.removeAt(out.lastIndex)
                else -> if (isSafeName(part)) out.add(part) else return null
            }
        }
        return out.joinToString("/").ifEmpty { null }
    }

    /** Both readings of a link, decoded first: the caller takes the one that exists. */
    fun candidates(folder: String, link: String): List<String> =
        listOfNotNull(resolve(folder, link), resolve(folder, link, decode = false)).distinct()

    /** UTF-8 "%XX" sequences; anything else, a lone "%" included, stays as it is. */
    fun percentDecode(text: String): String {
        if ('%' !in text) return text
        val out = StringBuilder()
        val bytes = ByteArrayOutputStream()
        fun flush() {
            if (bytes.size() > 0) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.reset()
            }
        }
        var i = 0
        while (i < text.length) {
            val hi = if (text[i] == '%' && i + 2 < text.length) Character.digit(text[i + 1], 16) else -1
            val lo = if (hi >= 0) Character.digit(text[i + 2], 16) else -1
            if (lo >= 0) {
                bytes.write(hi * 16 + lo)
                i += 3
            } else {
                flush()
                out.append(text[i++])
            }
        }
        flush()
        return out.toString()
    }

    /**
     * The file a "[[name]]" written in a note of [folder] means, among [paths]: next to the note, then from the
     * notes folder, then anywhere by name (the shortest path wins). ".md" may be left out.
     */
    fun wiki(folder: String, target: String, paths: Collection<String>): String? {
        val name = target.substringBefore('|').substringBefore('#').trim()
        if (name.isEmpty()) return null
        val wanted = listOf(name, "$name.md")
        for (base in listOf(folder, "")) {
            for (w in wanted) resolve(base, w, decode = false)?.let { if (it in paths) return it }
        }
        if ('/' in name) return null
        return paths.filter { p -> wanted.any { name(p).equals(it, ignoreCase = true) } }
            .minWithOrNull(compareBy<String> { it.count { c -> c == '/' } }.thenBy { it })
    }
}
