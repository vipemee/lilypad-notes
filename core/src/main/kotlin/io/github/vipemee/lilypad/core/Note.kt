package io.github.vipemee.lilypad.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** One line of the excerpt of a card. */
class ExcerptLine(val text: String, val heading: Boolean)

/** What the screens and the search need of a note. The file itself is never rewritten. */
class Note(
    /** The text without its front matter. */
    val body: String,
    val headings: List<String>,
    /** The first image of the note that is a file, as written. */
    val image: String?,
    /** Front matter "created", in milliseconds; null when absent or not a date. */
    val created: Long?,
) {
    fun excerpt(maxLines: Int): List<ExcerptLine> = excerptOf(body, maxLines)

    /** The body as plain text, for the search and its extracts. */
    fun plain(): String = excerptOf(body, Int.MAX_VALUE, code = true).joinToString("\n") { it.text }

    companion object {
        private val FENCE = Regex("^ {0,3}(```|~~~)")
        private val HEADING = Regex("^ {0,3}(#{1,6})[ \\t]+(.*?)(?:[ \\t]+#+)?[ \\t]*$")
        private val IMAGE = Regex("!\\[\\[([^\\]|]+)(?:\\|[^\\]]*)?]]|!\\[[^\\]]*]\\(\\s*(<[^>]*>|[^)]*?)(?:\\s+\"[^\"]*\")?\\s*\\)")
        private val TASK = Regex("^\\s*(?:[-*+]|\\d+[.)])\\s+\\[([ xX])]\\s+")
        private val BULLET = Regex("^\\s*[-*+]\\s+")
        private val QUOTE = Regex("^\\s*(?:>\\s?)+(?:\\[![A-Za-z]+]\\s*)?")
        private val LINK = Regex("\\[([^\\]]*)]\\((?:<[^>]*>|[^)]*)\\)")
        private val WIKI = Regex("\\[\\[([^\\]|]+)(?:\\|([^\\]]*))?]]")
        private val EMPHASIS = Regex("\\*\\*|__|~~|`|(?<![\\p{L}\\p{N}])[*_](?=\\S)|(?<=\\S)[*_](?![\\p{L}\\p{N}])")
        private val RULE = Regex("^\\s*([-*_=]\\s*){3,}$|^[\\s|:-]+$")
        private val TAG = Regex("<!--.*?-->|</?[A-Za-z][^>]*>")

        fun parse(text: String): Note {
            val (meta, body) = frontMatter(text.removePrefix("\uFEFF").replace("\r\n", "\n"))
            val headings = ArrayList<String>()
            var image: String? = null
            var fenced = false
            for (line in body.lineSequence()) {
                if (FENCE.containsMatchIn(line)) {
                    fenced = !fenced
                    continue
                }
                if (fenced) continue
                HEADING.find(line)?.let { m -> inline(m.groupValues[2]).takeIf { it.isNotEmpty() }?.let { headings.add(it) } }
                if (image == null) {
                    image = IMAGE.findAll(line).map { it.groupValues[1].ifEmpty { it.groupValues[2] }.trim() }
                        .firstOrNull { it.isNotEmpty() && !Paths.isExternal(it.removePrefix("<")) && isImageName(it.removeSuffix(">")) }
                }
            }
            return Note(body, headings, image, meta["created"]?.let { date(it) })
        }

        private val IMAGE_TYPES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic", "avif")

        fun isImageName(name: String) = name.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase() in IMAGE_TYPES

        /** The "key: value" lines between two "---" at the very start, and the rest. */
        fun frontMatter(text: String): Pair<Map<String, String>, String> {
            if (!text.startsWith("---\n")) return emptyMap<String, String>() to text
            val lines = text.split('\n')
            val end = (1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" || lines[it].trimEnd() == "..." }
                ?: return emptyMap<String, String>() to text
            val block = lines.subList(1, end)
            // Two rules with text between them are not front matter.
            val yaml = block.all { it.isBlank() || it.startsWith(" ") || it.startsWith("#") || it.startsWith("-") || ':' in it }
            if (!yaml) return emptyMap<String, String>() to text
            val map = block.filter { ':' in it && !it.startsWith(" ") }
                .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim().trim('"', '\'') }
            return map to lines.drop(end + 1).joinToString("\n")
        }

        private fun date(value: String): Long? {
            val v = value.trim().replace(' ', 'T')
            val zone = ZoneId.systemDefault()
            return runCatching { OffsetDateTime.parse(v).toInstant().toEpochMilli() }
                .recoverCatching { LocalDateTime.parse(v).atZone(zone).toInstant().toEpochMilli() }
                .recoverCatching { LocalDate.parse(v).atStartOfDay(zone).toInstant().toEpochMilli() }
                .getOrNull()
        }

        private fun inline(text: String) = text
            .replace(IMAGE, "")
            .replace(WIKI) { it.groupValues[2].ifEmpty { it.groupValues[1] } }
            .replace(LINK) { it.groupValues[1] }
            .replace(TAG, "")
            .replace(EMPHASIS, "")
            .trim()

        private fun excerptOf(body: String, maxLines: Int, code: Boolean = false): List<ExcerptLine> {
            val out = ArrayList<ExcerptLine>()
            var fenced = false
            for (line in body.lineSequence()) {
                if (out.size >= maxLines) break
                if (FENCE.containsMatchIn(line)) {
                    fenced = !fenced
                    continue
                }
                if (fenced) {
                    if (code && line.isNotBlank()) out.add(ExcerptLine(line.trim(), false))
                    continue
                }
                if (RULE.matches(line)) continue
                val heading = HEADING.find(line)
                var text = heading?.groupValues?.get(2) ?: line.replace(QUOTE, "")
                var mark = ""
                val task = TASK.find(text)
                if (task != null) {
                    mark = if (task.groupValues[1] == " ") "\u2610 " else "\u2611 "
                    text = text.substring(task.range.last + 1)
                } else if (BULLET.containsMatchIn(text)) {
                    mark = "\u2022 "
                    text = text.replace(BULLET, "")
                }
                if (text.trimStart().startsWith("|")) text = text.trim().trim('|').split('|').joinToString("  ") { it.trim() }
                text = inline(text)
                if (text.isNotEmpty() && text != "$$") out.add(ExcerptLine(mark + text, heading != null))
            }
            return out
        }
    }
}
