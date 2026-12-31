package io.github.vipemee.lilypad.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor

/** A recipe for another number of people: a text to show, never one to save. */
object Servings {
    private const val PEOPLE = "(?:personnes?|pers\\b\\.?|convives?|couverts?|portions?|parts?|people|persons?|servings?|serves)"
    private const val RANGE = "(\\d{1,3})(\\s*(?:/|-|–|à|ou|to|or)\\s*)?(?:(?<=\\D)(\\d{1,3}))?"

    /** "4 personnes", "2 / 3 personnes", also inside a sentence. */
    private val COUNTED = Regex("(?i)(?<![\\d.,/])$RANGE\\s*$PEOPLE(?!\\p{L})")
    /** "Personnes : 4", "Serves 4". */
    private val NAMED = Regex("(?i)(?<!\\p{L})$PEOPLE\\s*:?\\s*$RANGE(?![\\d.,]*\\d|\\s*\\p{L})")
    /** A line that says only this: "Pour 4", "Pour 6 croissants", but not "Pour 120 g" nor "Pour 30 min". */
    private val FOR = Regex("(?i)^[^\\p{L}\\d]*(?:pour|for|makes)\\s+$RANGE(?:\\s*[^\\p{L}\\d]*|\\s+(?!${Ingredients.UNIT}|(?:min|minutes?|h|heures?|hours?|jours?|days?)(?!\\p{L}))\\p{L}[^\\d]*)$")

    private fun said(row: String): MatchResult? = (COUNTED.find(row) ?: NAMED.find(row) ?: FOR.find(row))
        ?.takeIf { m -> m.groupValues[1].toInt() > 0 }

    /** The rows that may say for how many the recipe is: the headings, the ingredients, and what comes before them. */
    private fun places(rows: List<String>): List<Int> {
        val found = ArrayList<Int>()
        var fenced = false
        var before = true
        var level = 0
        for ((i, row) in rows.withIndex()) {
            if (Ingredients.FENCE.containsMatchIn(row)) fenced = !fenced
            if (fenced) continue
            val heading = Ingredients.HEADING.matchEntire(row)
            if (heading != null) {
                val depth = heading.groupValues[1].length
                val ingredients = Ingredients.TITLE.matches(heading.groupValues[2])
                if (ingredients) {
                    before = false
                    level = depth
                } else if (level > 0 && depth <= level) {
                    level = 0
                }
            }
            if (before || level > 0) found.add(i)
        }
        return found
    }

    /** For how many the recipe is, when it says so; the first number of "2 / 3 personnes". */
    fun of(text: String): Int? {
        val rows = Ingredients.body(text)
        return places(rows).firstNotNullOfOrNull { said(rows[it]) }?.groupValues?.get(1)?.toInt()
    }

    /**
     * The recipe with the quantities of its ingredients, and the number of people it gives, times [to] / [from].
     * The preparation is left as it is. Every row stays on its line. [comma]: decimals as in "1,5" where the line has none.
     */
    fun adapt(text: String, from: Int, to: Int, comma: Boolean): String {
        if (from <= 0 || to <= 0 || from == to) return text
        val body = Ingredients.body(text)
        val rows = body.toMutableList()
        val people = places(body).filter { said(body[it]) != null }.toSet()
        for (i in people) rows[i] = body[i].replaceRange(said(body[i])!!.range, times(said(body[i])!!.value, from, to))
        for (item in Ingredients.located(body)) if (item.index !in people) rows[item.index] = line(body[item.index], from, to, comma)
        val all = text.removePrefix("\uFEFF").lines()
        return (all.dropLast(body.size) + rows).joinToString("\n")
    }

    /** People come whole: 3 for 4, asked for 6, "2 / 3" gives "3 / 5". */
    private fun times(said: String, from: Int, to: Int) =
        Regex("\\d+").replace(said) { maxOf(1L, Math.round(it.value.toDouble() * to / from)).toString() }

    // ── one line ──────────────────────────────────────────────────────────

    private const val FRACTIONS = "½¼¾⅓⅔"
    private val VALUES = mapOf('½' to 1 / 2.0, '¼' to 1 / 4.0, '¾' to 3 / 4.0, '⅓' to 1 / 3.0, '⅔' to 2 / 3.0)
    /** "1 000", "1 1/2", "1/2", "1 ½", "2,5". */
    private const val NUMBER = "(?:\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})+(?!\\d)|\\d+\\s+\\d\\s*/\\s*\\d(?!\\d)|\\d+\\s*/\\s*\\d+|\\d+(?:[.,]\\d+)?(?:\\s*[$FRACTIONS])?|[$FRACTIONS])"
    private const val TO = "\\s*(?:-|–|à|ou|to|or)\\s*"
    private val PRODUCT = Regex("\\d+(?:[.,]\\d+)?\\s*\\\\?[*x×]\\s*\\d+(?:[.,]\\d+)?\\s*\\\\?=\\s*(?=\\d)")
    private val AMOUNT = Regex("(?i)(?<![\\p{L}\\d.,/$FRACTIONS])($NUMBER)(?:($TO)($NUMBER))?(\\s*)(${Ingredients.UNIT})?")
    private val ARTICLE = Regex("(?i)^(?:une?|an?)(?=\\s+${Ingredients.UNIT})")
    /** What a number has after it when it is no quantity: "70 %", "180 °C", "3 min". */
    private val OTHER = Regex("(?i)^\\s*(?:%|°|degr|mm(?!\\p{L})|min(?:utes?)?(?!\\p{L})|h(?:eures?|ours?)?(?!\\p{L})|\\\\?[*]\\s*\\d|[x×]\\s*\\d+\\s*\\\\?=)")
    private val SIZE = Regex("(?i)^(?:cm|mm)")
    /** Links, pictures, tags and code: their numbers are part of a name. */
    private val KEPT = Regex("]\\([^)]*\\)|!?\\[\\[(?:[^\\]|]*\\||[^\\]|]*(?=]]))|<[^>]*>|`[^`]*`|https?://\\S+")
    /** "2 boîtes de 400 g", "2 x 125 g": the count changes, not the size of each. */
    private val EACH = Regex("(?i)(?:(?<!\\p{L})(?:de|of)\\s+|(?<!\\p{L})d['’]\\s*|\\d\\s*[x×]\\s*)[*_]*$")
    private val COUNTS = Regex("(?:^|[(|+:×]|(?<!\\p{L})(?:ou|or|et|and|environ|about|soit)\\s)\\s*[*_(]*$")

    /** "farine type 55", "farine T 55". */
    private val KIND = Regex("(?i)(?<!\\p{L})(?:type|t|n[o\u00B0]?)\\.?\\s*$")

    internal fun line(row: String, from: Int, to: Int, comma: Boolean): String {
        val start = Ingredients.MARKER.find(row)?.value?.length ?: 0
        // "170*2=340": what counts is the result.
        var text = PRODUCT.replace(row.substring(start), "")
        ARTICLE.find(text.trimStart('*', '_'))?.let { text = text.replaceFirst(it.value, "1") }
        val kept = KEPT.findAll(text).map { it.range }.toList()
        val dot = Regex("\\d\\.\\d").containsMatchIn(text)
        val decimals = if (dot) '.' else if (comma || Regex("\\d,\\d").containsMatchIn(text)) ',' else '.'
        var counted = false
        val new = AMOUNT.replace(text) { m ->
            val before = text.substring(0, m.range.first)
            val after = text.substring(m.range.last + 1)
            val unit = m.groupValues[5]
            val nested = before.count { it == '(' } > before.count { it == ')' }
            val quantity = when {
                kept.any { m.range.first in it } -> false
                OTHER.containsMatchIn(after) || SIZE.containsMatchIn(unit) -> false
                // "7up"
                unit.isEmpty() && m.groupValues[4].isEmpty() && after.firstOrNull()?.isLetter() == true -> false
                counted && EACH.containsMatchIn(before) -> false
                unit.isNotEmpty() -> true
                // Without a unit, only where a line, a cell or a bracket counts something, or at its end ("Lait 20"): not "farine type 55".
                else -> nested || COUNTS.containsMatchIn(before) || after.isBlank() && !KIND.containsMatchIn(before)
            }
            if (!quantity) return@replace m.value
            if (!nested) counted = true
            val metric = METRIC.matches(unit)
            val a = shown(value(m.groupValues[1]) * to / from, metric, decimals)
            val b = m.groupValues[3].takeIf { it.isNotEmpty() }?.let { m.groupValues[2] + shown(value(it) * to / from, metric, decimals) }.orEmpty()
            a + b + m.groupValues[4] + unit
        }
        return row.substring(0, start) + new
    }

    private val METRIC = Regex("(?i)(?:kg|gr?|mg|cl|ml|dl|l|litres?|liters?|grammes?|grams?|oz|lbs?)\\.?")

    private fun value(text: String): Double {
        val sign = text.lastOrNull()?.let { VALUES[it] }
        if (sign != null) return (text.dropLast(1).trim().ifEmpty { "0" }.replace(',', '.').toDoubleOrNull() ?: 0.0) + sign
        if ('/' in text) {
            val (top, bottom) = text.split('/').map { it.trim() }
            val parts = top.split(Regex("\\s+")).map { it.toDouble() }
            val divisor = bottom.toDouble().takeIf { it > 0 } ?: 1.0
            return if (parts.size == 2) parts[0] + parts[1] / divisor else parts[0] / divisor
        }
        return text.replace(Regex("\\s"), "").replace(',', '.').toDouble()
    }

    /** Eggs and spoons in halves, thirds and quarters; weights and volumes as a scale shows them. */
    private fun shown(value: Double, metric: Boolean, decimals: Char): String {
        val whole = floor(value + 1e-6)
        val rest = value - whole
        if (!metric && value < 20) {
            if (rest < 0.02 && whole > 0) return whole.toLong().toString()
            VALUES.entries.firstOrNull { abs(it.value - rest) < 0.02 }?.let { return if (whole > 0) "${whole.toLong()} ${it.key}" else it.key.toString() }
        }
        val digits = if (value >= 20) 0 else if (value >= 2) 1 else if (value >= 0.1) 2 else 3
        val text = BigDecimal(value).setScale(digits, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return text.replace('.', decimals)
    }
}
