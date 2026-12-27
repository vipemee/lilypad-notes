package io.github.vipemee.lilypad.core

/** The lines of a recipe's ingredients, as plain text to be sent to a list app. */
object Ingredients {
    private val HEADING = Regex("^ {0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    /** "Ingredients", "Ingrédients (4 personnes)", also in bold or after a sign. */
    private val TITLE = Regex("(?i)^[^\\p{L}]*ingr[eé]dients?(?!\\p{L}).*")
    private val FENCE = Regex("^\\s*(```|~~~)")
    private val MARKER = Regex("^\\s*(?:>\\s*)*(?:(?:[-*+•]|\\d+[.)])(?:\\s+|$))?(?:\\[[ xX]?]\\s*|[☐☑☒]\\s*)?")
    private val LISTED = Regex("^\\s*(?:>\\s*)*(?:[-*+•]|\\d+[.)])\\s+.*|^\\s*[☐☑☒].*")
    private val RULE = Regex("^\\s*\\|?[\\s:|-]*-[\\s:|-]*$")

    /** What is under the "Ingredients" headings of the note, sub-headings included; empty without one. */
    fun of(text: String): List<String> {
        val rows = body(text)
        val found = ArrayList<String>()
        var level = 0
        val section = ArrayList<String>()
        fun close() {
            found.addAll(lines(section))
            section.clear()
        }
        var fenced = false
        for (row in rows) {
            if (FENCE.containsMatchIn(row)) fenced = !fenced
            val heading = if (fenced) null else HEADING.matchEntire(row)
            if (heading != null) {
                val depth = heading.groupValues[1].length
                if (level > 0 && depth > level) continue
                close()
                level = if (TITLE.matches(heading.groupValues[2])) depth else 0
            } else if (level > 0 && !fenced) {
                section.add(row)
            }
        }
        close()
        return found
    }

    /** The lines of a selected piece of text. */
    fun selected(text: String): List<String> = lines(Lines.split(text).map { it.trimEnd('\r', '\n') }.filterNot { HEADING.matches(it) })

    private fun body(text: String): List<String> {
        val rows = text.removePrefix("\uFEFF").lines()
        if (rows.firstOrNull()?.trim() != "---") return rows
        val end = rows.drop(1).indexOfFirst { it.trim() == "---" }
        return if (end < 0) rows else rows.drop(end + 2)
    }

    /** With lists, the other lines are prose; without any, each line is an ingredient. Table rows count. */
    private fun lines(rows: List<String>): List<String> {
        // An item left empty, as in a new recipe, does not turn the lines around it into prose.
        val listed = rows.any { it.trim().startsWith("|") || LISTED.matches(it) && said(plain(it.replaceFirst(MARKER, ""))) }
        val out = ArrayList<String>()
        for ((i, row) in rows.withIndex()) {
            val trimmed = row.trim()
            val value = when {
                trimmed.startsWith("|") -> {
                    // The line of dashes and the titles above it say nothing to buy.
                    if (RULE.matches(row) || rows.getOrNull(i + 1)?.let { RULE.matches(it) } == true) continue
                    trimmed.trim('|').split('|').map { plain(it) }.filter { it.isNotEmpty() }.joinToString(" : ")
                }
                LISTED.matches(row) || !listed -> plain(row.replaceFirst(MARKER, ""))
                else -> continue
            }
            // "For the dough:" announces, it is not bought.
            if (said(value) && !value.endsWith(':')) out.add(value)
        }
        return out
    }

    /** A bullet, a box or a line of dashes alone says nothing. */
    private fun said(value: String) = value.any { it.isLetterOrDigit() }

    private fun plain(text: String) = text
        .replace(Regex("!\\[\\[[^\\]]*]]|!\\[[^\\]]*]\\([^)]*\\)|<[^>]*>"), "")
        .replace(Regex("\\[\\[(?:[^\\]|]*\\|)?([^\\]]*)]]"), "$1")
        .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\*\\*|__|~~|==|`"), "")
        .replace(Regex("(?<![\\p{L}\\d])[*_]|[*_](?![\\p{L}\\d])"), "")
        .trim()

    /** As a Markdown list, which list apps read line by line. */
    fun message(lines: List<String>): String = lines.joinToString("\n") { "- $it" }
}
