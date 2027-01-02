package io.github.vipemee.lilypad.core

/** What a recipe needs, and how much of it ("" when it does not say). */
data class Ingredient(val name: String, val quantity: String = "")

/** An ingredient of the user's recipes, with the quantities they give, the most usual first. */
class Known(val name: String, val quantities: List<String>)

/** The ingredients of the recipes: read from the notes, proposed for a new one, sent to a list app. */
object Ingredients {
    internal val HEADING = Regex("^ {0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    /** "Ingredients", "Ingrédients (4 personnes)", also in bold or after a sign. */
    internal val TITLE = Regex("(?i)^[^\\p{L}]*ingr[eé]dients?(?!\\p{L}).*")
    internal val FENCE = Regex("^\\s*(```|~~~)")
    internal val MARKER = Regex("^\\s*(?:>\\s*)*(?:(?:[-*+•]|\\d+[.)])(?:\\s+|$))?(?:\\[[ xX]?]\\s*|[☐☑☒]\\s*)?")
    private val LISTED = Regex("^\\s*(?:>\\s*)*(?:[-*+•]|\\d+[.)])\\s+.*|^\\s*[☐☑☒].*")
    /** "For 4 people" alone on its line, as [Templates.recipe] writes it. */
    private val FOR_PEOPLE = Regex("(?i)^[^\\p{L}\\d]*(?:pour|for)\\s+\\d{1,3}\\s+(?:personnes?|people|persons?)[^\\p{L}\\d]*$")
    private val RULE = Regex("^\\s*\\|?[\\s:|-]*-[\\s:|-]*$")

    /** A recipe is a note with an "Ingredients" heading, even with nothing under it yet: no mark to set, none to lose. */
    fun isRecipe(text: String): Boolean {
        var fenced = false
        return body(text).any { row ->
            if (FENCE.containsMatchIn(row)) fenced = !fenced
            !fenced && HEADING.matchEntire(row)?.let { TITLE.matches(it.groupValues[2]) } == true
        }
    }

    /** What is under the "Ingredients" headings of the note, sub-headings included; empty without one. */
    fun of(text: String): List<String> = located(body(text)).map { it.value }

    /** The same with the row of each, among [rows]. */
    internal fun located(rows: List<String>): List<IndexedValue<String>> {
        val found = ArrayList<IndexedValue<String>>()
        var level = 0
        val section = ArrayList<IndexedValue<String>>()
        fun close() {
            found.addAll(lines(section))
            section.clear()
        }
        var fenced = false
        for ((i, row) in rows.withIndex()) {
            if (FENCE.containsMatchIn(row)) fenced = !fenced
            val heading = if (fenced) null else HEADING.matchEntire(row)
            if (heading != null) {
                val depth = heading.groupValues[1].length
                if (level > 0 && depth > level) continue
                close()
                level = if (TITLE.matches(heading.groupValues[2])) depth else 0
            } else if (level > 0 && !fenced) {
                section.add(IndexedValue(i, row))
            }
        }
        close()
        return found
    }

    /** The lines of a selected piece of text. */
    fun selected(text: String): List<String> = lines(Lines.split(text).map { it.trimEnd('\r', '\n') }.filterNot { HEADING.matches(it) }.withIndex().toList()).map { it.value }

    /** The rows of the note without its front matter. */
    internal fun body(text: String): List<String> {
        val rows = text.removePrefix("\uFEFF").lines()
        if (rows.firstOrNull()?.trim() != "---") return rows
        val end = rows.drop(1).indexOfFirst { it.trim() == "---" }
        return if (end < 0) rows else rows.drop(end + 2)
    }

    /** With lists, the other lines are prose; without any, each line is an ingredient. Table rows count. */
    private fun lines(section: List<IndexedValue<String>>): List<IndexedValue<String>> {
        val rows = section.map { it.value }
        // An item left empty, as in a new recipe, does not turn the lines around it into prose.
        val listed = rows.any { it.trim().startsWith("|") || LISTED.matches(it) && said(plain(it.replaceFirst(MARKER, ""))) }
        val out = ArrayList<IndexedValue<String>>()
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
            if (said(value) && !value.endsWith(':') && !FOR_PEOPLE.matches(value)) out.add(IndexedValue(section[i].index, value))
        }
        return out
    }

    /** A bullet, a box or a line of dashes alone says nothing. */
    private fun said(value: String) = value.any { it.isLetterOrDigit() }

    internal fun plain(text: String) = text
        .replace(Regex("\\\\([*_~+.=-])"), "$1")
        .replace(Regex("!\\[\\[[^\\]]*]]|!\\[[^\\]]*]\\([^)]*\\)|<[^>]*>"), "")
        .replace(Regex("\\[\\[(?:[^\\]|]*\\|)?([^\\]]*)]]"), "$1")
        .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\*\\*|__|~~|==|`"), "")
        .replace(Regex("(?<![\\p{L}\\d])[*_]|[*_](?![\\p{L}\\d])"), "")
        .trim()

    // ── quantities ────────────────────────────────────────────────────────

    private const val NUMBER = "(?:\\d+(?:[.,]\\d+)?(?:\\s*/\\s*\\d+)?(?:\\s*[½¼¾⅓⅔])?|[½¼¾⅓⅔])"
    private const val SPOON = "c(?:uill?(?:[eè]res?|\\.)?)?\\.?[\\s-]*[àa][\\s-]*(?:soupe|caf[eé]|th[eé]|s\\.?|c\\.?)"
    internal const val UNIT = "(?:kg|gr?|mg|cl|ml|dl|l|litres?|liters?|grammes?|grams?|$SPOON|càs|càc|cas|cac|cs|cc|" +
        "tbsp|tsp|tablespoons?|teaspoons?|cups?|tasses?|verres?|pincées?|pinch(?:es)?|gousses?|cloves?|tranches?|slices?|" +
        "sachets?|bo[iî]tes?|cans?|tins?|pots?|briques?|bottes?|bunch(?:es)?|brins?|sprigs?|feuilles?|leaves|poignées?|handfuls?|" +
        "oz|lbs?|paquets?|packets?|rouleaux?|noix|noisettes?|doses?|bouchons?|traits?|filets?|gouttes?|drops?|cm)(?![\\p{L}])\\.?"
    private const val AMOUNT = "$NUMBER(?:\\s*(?:-|–|à|to)\\s*$NUMBER)?"
    private const val MEASURE = "$AMOUNT(?:\\s*$UNIT)?"
    private const val OF = "(?:(?:de|of)\\s+|d['’]\\s*)?"

    private val LEADING = Regex("(?i)^($MEASURE(?:\\s*\\+\\s*$MEASURE(?=\\s+(?:de\\s|d['’])))?(?:\\s*\\([^)]*\\)(?=\\s+(?:de\\s|d['’])))?)(?![\\p{L}\\d*])\\s*$OF(.*)$")
    private val ARTICLE = Regex("(?i)^(?:une?|an?)\\s+($UNIT)\\s*$OF(.+)$")
    private val WRITTEN = Regex("^(.*?\\S)\\s+[:×]\\s+(\\S.*)$")
    private val TRAILING = Regex("(?i)^(.*?\\p{L}.*?)\\s*(?::\\s*|\\()($MEASURE)\\)?$")
    private val MEASURED = Regex("(?i)^(.*?\\p{L}.*?)\\s+($AMOUNT\\s*$UNIT|\\d+\\s*\\*\\s*\\d+\\s*=\\s*\\d+)$")

    /**
     * What a line needs and how much: "Farine : 200 g", as the app writes it, or as people do ("200 g de
     * farine", "Sucre 45 g"). A line that does not read so is a name as a whole.
     */
    fun split(line: String): Ingredient {
        val text = line.trim().trimEnd('.', ',', ';').trim()
        WRITTEN.matchEntire(text)?.let { return Ingredient(it.groupValues[1], it.groupValues[2]) }
        ARTICLE.matchEntire(text)?.let { return Ingredient(it.groupValues[2].trim(), "1 " + it.groupValues[1]) }
        LEADING.matchEntire(text)?.let {
            val (quantity, name) = it.destructured
            if (name.isNotBlank()) return Ingredient(name.trim(), quantity.trim())
            // "2 noix": the word taken for a unit is what is wanted.
            val word = quantity.substringAfter(' ', "")
            if (word.isNotEmpty()) return Ingredient(word, quantity.substringBefore(' '))
        }
        (TRAILING.matchEntire(text) ?: MEASURED.matchEntire(text))?.let { return Ingredient(it.groupValues[1].trim(), it.groupValues[2].trim()) }
        return Ingredient(text)
    }

    /** One line of a recipe; [split] gives the same ingredient back. */
    fun line(item: Ingredient): String {
        val name = item.name.replace(Regex("\\s+"), " ").replace(Regex(" [:×] "), " - ").trim()
        val quantity = item.quantity.replace(Regex("\\s+"), " ").trim()
        return if (quantity.isEmpty()) name else "$name : $quantity"
    }

    /** As a Markdown list, which list apps read line by line; the quantity is set apart as FrogTick reads it. */
    fun message(items: List<Ingredient>): String =
        items.joinToString("\n") { if (it.quantity.isEmpty()) "- ${it.name}" else "- ${it.name} × ${it.quantity}" }

    // ── proposals ─────────────────────────────────────────────────────────

    /** What names are compared by: no case, no accent, no final "s". */
    private fun key(name: String): String {
        val key = Search.fold(Search.normalize(name)).trim().replace("œ", "oe")
        return if (key.length > 3 && key.endsWith('s')) key.dropLast(1) else key
    }

    private fun usual(all: List<String>) = all.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

    /** Every ingredient of the recipes among [notes], the most used first. */
    fun known(notes: Sequence<String>): List<Known> = notes.flatMap { of(it) }.map { split(it) }.filter { said(it.name) }
        .groupBy { key(it.name) }.values.sortedWith(compareByDescending<List<Ingredient>> { it.size }.thenBy { key(it[0].name) })
        .map { same -> Known(usual(same.map { it.name })[0], usual(same.map { it.quantity }.filter { it.isNotEmpty() })) }

    /** Those with a word that starts as [typed]; the names that start so come first. */
    fun propose(known: List<Known>, typed: String): List<Known> {
        val start = Search.fold(Search.normalize(typed)).trim().replace("œ", "oe")
        if (start.isEmpty()) return known
        val (first, others) = known.filter { k -> (" " + key(k.name).replace('\'', ' ').replace('’', ' ')).contains(" $start") || key(k.name).startsWith(start) }
            .partition { key(it.name).startsWith(start) }
        return first + others
    }

    /** The quantities the other recipes give for [name]. */
    fun quantities(known: List<Known>, name: String): List<String> = known.firstOrNull { key(it.name) == key(name) }?.quantities.orEmpty()
}
