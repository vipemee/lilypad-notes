package io.github.vipemee.lilypad.core

import java.text.Normalizer

/** Search: accents and case ignored; title before heading before body, exact before prefix before typo. */
object Search {
    private val folded = java.util.concurrent.ConcurrentHashMap<Char, Char>()

    /** Lower case without accents, one character for one: positions in the result are positions in [text]. */
    fun fold(text: String): String {
        val out = CharArray(text.length)
        for (i in text.indices) {
            val c = text[i]
            out[i] = when {
                c.code < 128 -> c.lowercaseChar()
                c.isSurrogate() -> c
                else -> folded.getOrPut(c) { Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar() }
            }
        }
        return String(out)
    }

    /** A file name can come decomposed (an accent as a separate character): composed first, then folded. */
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

    /** Words of a text already folded. */
    fun words(folded: String): List<String> {
        val out = ArrayList<String>()
        var start = -1
        for (i in 0..folded.length) {
            val inWord = i < folded.length && folded[i].isLetterOrDigit()
            if (inWord && start < 0) start = i
            if (!inWord && start >= 0) {
                out.add(folded.substring(start, i))
                start = -1
            }
        }
        return out
    }

    fun terms(query: String): List<String> = words(fold(normalize(query))).distinct()

    /** How many letters may differ: none for short words, one, then two for long ones. */
    fun allowedTypos(term: String) = when {
        term.length < 4 -> 0
        term.length < 8 -> 1
        else -> 2
    }

    /** Words of [vocabulary] close to [term], which are not simply words that start with it. */
    fun close(term: String, vocabulary: Collection<String>, max: Int): List<String> {
        val allowed = allowedTypos(term)
        if (allowed == 0) return emptyList()
        return vocabulary.asSequence()
            .filter { !it.startsWith(term) && it.length >= term.length - allowed }
            .mapNotNull { word ->
                // Also against the start of the word, so that a typo in a word not typed to its end is found.
                val d = minOf(distance(term, word, allowed), distance(term, word.take(term.length), allowed))
                if (d <= allowed) word to d else null
            }
            .sortedWith(compareBy({ it.second }, { it.first }))
            .take(max).map { it.first }.toList()
    }

    /** Edits (a swap of neighbours counts as one), or [limit] + 1 when there are more than [limit]. */
    fun distance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var before = IntArray(b.length + 1)
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            var best = i
            for (j in 1..b.length) {
                var d = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d = minOf(d, before[j - 2] + 1)
                current[j] = d
                best = minOf(best, d)
            }
            if (best > limit) return limit + 1
            val spare = before
            before = previous
            previous = current
            current = spare
        }
        return minOf(previous[b.length], limit + 1)
    }

    class Doc(val id: String, val title: String, val headings: List<String>, val body: String, val modified: Long)

    class Hit(
        val id: String,
        val score: Int,
        val extract: String,
        /** Places of [extract] to highlight. */
        val marks: List<IntRange>,
        /** The words that matched, folded: what to look for in the note. */
        val words: List<String>,
    )

    private const val EXACT = 3
    private const val PREFIX = 2
    private const val TYPO = 1

    /**
     * The documents that hold every term (itself, a word starting with it, or one of its close words in
     * [typos]), best first.
     */
    fun rank(terms: List<String>, typos: Map<String, List<String>>, docs: List<Doc>, extractLength: Int): List<Hit> {
        if (terms.isEmpty()) return emptyList()
        val hits = ArrayList<Pair<Hit, Long>>()
        for (doc in docs) {
            val title = fold(normalize(doc.title))
            val fields = listOf(3 to words(title), 2 to words(fold(doc.headings.joinToString("\n"))), 1 to words(fold(doc.body)))
            var score = 0
            val found = LinkedHashSet<String>()
            var all = true
            for (term in terms) {
                val close = typos[term].orEmpty()
                var best = 0
                for ((weight, words) in fields) {
                    for (w in words) {
                        val quality = when {
                            w == term -> EXACT
                            w.startsWith(term) -> PREFIX
                            close.any { w == it } -> TYPO
                            else -> 0
                        }
                        if (quality == 0) continue
                        found.add(if (quality == TYPO) w else term)
                        best = maxOf(best, weight * 10 + quality)
                    }
                }
                if (best == 0) {
                    all = false
                    break
                }
                score += best
            }
            if (!all) continue
            val (extract, marks) = extract(doc.body, found, extractLength)
            hits.add(Hit(doc.id, score, extract, marks, found.toList()) to doc.modified)
        }
        return hits.sortedWith(compareByDescending<Pair<Hit, Long>> { it.first.score }.thenByDescending { it.second }.thenBy { it.first.id })
            .map { it.first }
    }

    /** Where the words of [found] start a word of [folded]. */
    fun matches(folded: String, found: Collection<String>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (word in found) {
            var at = folded.indexOf(word)
            while (at >= 0) {
                if (at == 0 || !folded[at - 1].isLetterOrDigit()) out.add(at until at + word.length)
                at = folded.indexOf(word, at + 1)
            }
        }
        return out.sortedBy { it.first }
    }

    /** About [length] characters around the first match of [text], on one line. */
    fun extract(text: String, found: Collection<String>, length: Int): Pair<String, List<IntRange>> {
        val flat = text.replace('\n', ' ')
        val first = matches(fold(flat), found).firstOrNull()?.first ?: 0
        var start = maxOf(0, first - length / 4)
        if (start > 0) flat.lastIndexOf(' ', start).let { start = if (it >= 0) it + 1 else start }
        var end = minOf(flat.length, start + length)
        if (end < flat.length) flat.indexOf(' ', end).let { if (it in end..end + 20) end = it }
        val cut = (if (start > 0) "\u2026" else "") + flat.substring(start, end) + (if (end < flat.length) "\u2026" else "")
        return cut to matches(fold(cut.replace('\u2026', ' ')), found)
    }
}

enum class Sort { MODIFIED, TITLE, CREATED, OPENED }

/** One card: what sorting looks at. */
class Card(val path: String, val title: String, val modified: Long, val created: Long, val opened: Long)

object Sorting {
    /** By title as a person would: case and accents ignored, numbers by value ("Note 2" before "Note 10"). */
    val TITLES = Comparator<String> { a, b ->
        val x = Search.fold(Search.normalize(a))
        val y = Search.fold(Search.normalize(b))
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            if (x[i].isDigit() && y[j].isDigit()) {
                var k = i
                var l = j
                while (k < x.length && x[k].isDigit()) k++
                while (l < y.length && y[l].isDigit()) l++
                val m = x.substring(i, k).trimStart('0')
                val n = y.substring(j, l).trimStart('0')
                val c = if (m.length != n.length) m.length.compareTo(n.length) else m.compareTo(n)
                if (c != 0) return@Comparator c
                i = k
                j = l
            } else {
                if (x[i] != y[j]) return@Comparator x[i].compareTo(y[j])
                i++
                j++
            }
        }
        val rest = (x.length - i).compareTo(y.length - j)
        if (rest != 0) rest else a.compareTo(b)
    }

    /** Pinned notes on top, then by [sort]: dates newest first. */
    fun sort(cards: List<Card>, sort: Sort, pins: Set<String>): List<Card> {
        val byTitle = Comparator<Card> { a, b -> TITLES.compare(a.title, b.title) }
        val order: Comparator<Card> = when (sort) {
            Sort.TITLE -> byTitle
            Sort.MODIFIED -> compareByDescending<Card> { it.modified }.then(byTitle)
            Sort.CREATED -> compareByDescending<Card> { it.created }.then(byTitle)
            Sort.OPENED -> compareByDescending<Card> { it.opened }.thenByDescending { it.modified }.then(byTitle)
        }
        return cards.sortedWith(compareByDescending<Card> { it.path in pins }.then(order))
    }
}
