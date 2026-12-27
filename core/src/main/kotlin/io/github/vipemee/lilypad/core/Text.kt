package io.github.vipemee.lilypad.core

/**
 * Line work on note texts: what changed, the merge of two changes of one version, and putting the line endings
 * back as they were. Lines keep their ending, so that joining them gives the text again, byte for byte.
 */
object Lines {
    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it + 1 }
            out.add(text.substring(start, end))
            start = end
        }
        return out
    }

    /** Lines [start] until [end] of the old text are replaced by [lines]. */
    class Change(val start: Int, val end: Int, val lines: List<String>)

    private const val MAX_CELLS = 4_000_000L

    fun diff(old: List<String>, new: List<String>): List<Change> {
        var head = 0
        while (head < old.size && head < new.size && old[head] == new[head]) head++
        var tail = 0
        while (tail < old.size - head && tail < new.size - head && old[old.size - 1 - tail] == new[new.size - 1 - tail]) tail++
        val a = old.subList(head, old.size - tail)
        val b = new.subList(head, new.size - tail)
        if (a.isEmpty() && b.isEmpty()) return emptyList()
        // Too much to compare line by line: the whole middle counts as one change.
        if (a.isEmpty() || b.isEmpty() || a.size.toLong() * b.size > MAX_CELLS) return listOf(Change(head, head + a.size, b.toList()))

        val common = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
            common[i][j] = if (a[i] == b[j]) common[i + 1][j + 1] + 1 else maxOf(common[i + 1][j], common[i][j + 1])
        }
        val out = ArrayList<Change>()
        var i = 0
        var j = 0
        var from = 0
        var added = 0
        fun close() {
            if (i > from || j > added) out.add(Change(head + from, head + i, b.subList(added, j).toList()))
        }
        while (i < a.size && j < b.size) {
            if (a[i] == b[j]) {
                close()
                i++
                j++
                from = i
                added = j
            } else if (common[i + 1][j] >= common[i][j + 1]) i++ else j++
        }
        i = a.size
        j = b.size
        close()
        return out
    }

    private fun clash(x: Change, y: Change): Boolean = when {
        // Lines added at one place: their order, or what they were meant next to, cannot be known.
        x.start == x.end -> x.start >= y.start && x.start <= y.end
        y.start == y.end -> y.start >= x.start && y.start <= x.end
        else -> x.start < y.end && y.start < x.end
    }

    /** Both changes of [base] in one text; null when they touch the same lines. */
    fun merge(base: String, ours: String, theirs: String): String? {
        if (ours == theirs || theirs == base) return ours
        if (ours == base) return theirs
        val old = split(base)
        val mine = diff(old, split(ours))
        val other = diff(old, split(theirs))
        val all = ArrayList(mine)
        for (y in other) {
            if (mine.any { it.start == y.start && it.end == y.end && it.lines == y.lines }) continue
            if (mine.any { clash(it, y) }) return null
            all.add(y)
        }
        val out = StringBuilder()
        var at = 0
        for (c in all.sortedWith(compareBy<Change> { it.start }.thenBy { it.end })) {
            for (k in at until c.start) out.append(old[k])
            c.lines.forEach { out.append(it) }
            at = c.end
        }
        for (k in at until old.size) out.append(old[k])
        return out.toString()
    }
}

/**
 * The text of a note as the editor shows it (no byte order mark, "\n" only), and back to the file with its mark
 * and each untouched line's ending as they were.
 */
class Editable(private val original: String) {
    private val bom = original.startsWith("\uFEFF")
    private val body = if (bom) original.substring(1) else original
    val text: String = body.replace("\r\n", "\n")

    fun restore(edited: String): String {
        if (edited == text) return original
        val mark = if (bom) "\uFEFF" else ""
        if ("\r\n" !in body) return mark + edited
        val before = Lines.split(body)
        val beforePlain = before.map { it.replace("\r\n", "\n") }
        val after = Lines.split(edited)
        val crlf = before.count { it.endsWith("\r\n") }
        val usual = if (crlf * 2 >= before.count { it.endsWith("\n") }) "\r\n" else "\n"
        val out = StringBuilder(mark)
        var old = 0
        var new = 0
        fun keep(until: Int) {
            while (old < until) {
                out.append(before[old++])
                new++
            }
        }
        for (change in Lines.diff(beforePlain, after)) {
            keep(change.start)
            change.lines.forEach { out.append(if (it.endsWith("\n")) it.dropLast(1) + usual else it) }
            new += change.lines.size
            old = change.end
        }
        keep(before.size)
        return out.toString()
    }

    companion object {
        /** The text of a file, or null when it is not plain UTF-8: such a file is shown but never rewritten. */
        fun decode(data: ByteArray): String? = String(data, Charsets.UTF_8).takeIf { it.toByteArray(Charsets.UTF_8).contentEquals(data) }
    }
}

/** Checkboxes of a note. */
object Tasks {
    private val TASK = Regex("^(\\s*(?:>\\s?)*\\s*(?:[-*+]|\\d+[.)])\\s+\\[)([ xX])(?=](?:\\s|$))")

    /**
     * [text] with the checkbox of one line set to [checked]; null when that line has none. [line] counts from 0 in
     * the text without its front matter, as the read view gets it. Nothing else changes.
     */
    fun set(text: String, line: Int, checked: Boolean): String? {
        val plain = text.removePrefix("\uFEFF").replace("\r\n", "\n")
        val skipped = plain.split('\n').size - Note.frontMatter(plain).second.split('\n').size
        val lines = Lines.split(text).toMutableList()
        val at = line + skipped
        if (line < 0 || at >= lines.size) return null
        val bom = if (at == 0 && lines[at].startsWith("\uFEFF")) 1 else 0
        val content = lines[at].substring(bom).trimEnd('\n', '\r')
        val box = TASK.find(content)?.groups?.get(2) ?: return null
        val index = bom + box.range.first
        lines[at] = lines[at].substring(0, index) + (if (checked) 'x' else ' ') + lines[at].substring(index + 1)
        return lines.joinToString("")
    }
}

/** What the buttons of the editor do: the new text and where the selection goes. */
object Editing {
    class Result(val text: String, val start: Int, val end: Int)

    enum class Action { HEADING, BOLD, LIST, CHECKBOX, TABLE, CODE, LINK }

    fun apply(text: String, start: Int, end: Int, action: Action): Result {
        val a = start.coerceIn(0, text.length)
        val b = end.coerceIn(a, text.length)
        val selected = text.substring(a, b)
        fun replace(with: String, from: Int, to: Int) = Result(text.substring(0, a) + with + text.substring(b), a + from, a + to)
        fun wrap(before: String, after: String) = replace(before + selected + after, before.length, before.length + selected.length)
        fun lines(change: (String) -> String): Result {
            val from = text.lastIndexOf('\n', a - 1) + 1
            val last = if (b > a && text[b - 1] == '\n') b - 1 else b
            val to = text.indexOf('\n', last).let { if (it < 0) text.length else it }
            val changed = text.substring(from, to).split('\n').joinToString("\n", transform = change)
            val new = text.substring(0, from) + changed + text.substring(to)
            val cursor = from + changed.length
            return if (a == b) Result(new, cursor, cursor) else Result(new, from, cursor)
        }
        return when (action) {
            Action.BOLD -> wrap("**", "**")
            Action.CODE -> if ('\n' in selected) wrap("```\n", "\n```") else wrap("`", "`")
            Action.LINK -> replace("[$selected](https://)", if (selected.isEmpty()) 1 else selected.length + 3, if (selected.isEmpty()) 1 else selected.length + 11)
            Action.HEADING -> lines { line ->
                val level = line.takeWhile { it == '#' }.length
                val rest = line.drop(level).trimStart()
                if (level >= 3) rest else "#".repeat(level + 1) + " " + rest
            }
            Action.LIST -> lines { if (it.startsWith("- ")) it.drop(2) else "- $it" }
            Action.CHECKBOX -> lines {
                when {
                    it.startsWith("- [ ] ") || it.startsWith("- [x] ") -> it.drop(6)
                    it.startsWith("- ") -> "- [ ] " + it.drop(2)
                    else -> "- [ ] $it"
                }
            }
            Action.TABLE -> {
                val lead = if (a == 0 || text[a - 1] == '\n') "" else "\n"
                val table = "$lead|  |  |\n| --- | --- |\n|  |  |\n"
                replace(table, lead.length + 2, lead.length + 2)
            }
        }
    }
}

/** Undo and redo of the editor. Typing that goes on in one place is one step. */
class History(private val limit: Int) {
    private class Step(var at: Int, var removed: String, var added: String)

    private val done = ArrayDeque<Step>()
    private val undone = ArrayDeque<Step>()
    private var open = false

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()

    /** At [at], [removed] was replaced by [added]. */
    fun record(at: Int, removed: String, added: String) {
        if (removed == added) return
        // A keyboard rewrites the word being typed: only what really changed counts.
        var head = 0
        while (head < removed.length && head < added.length && removed[head] == added[head]) head++
        if (head > 0) return record(at + head, removed.substring(head), added.substring(head))
        undone.clear()
        val last = done.lastOrNull()
        val typing = open && last != null && removed.isEmpty() && added.length == 1 && added != "\n" && added != " " &&
            last.removed.isEmpty() && at == last.at + last.added.length
        if (typing) {
            last!!.added += added
        } else {
            done.addLast(Step(at, removed, added))
            while (done.size > limit) done.removeFirst()
        }
        open = added.length == 1
    }

    /** What to replace: [length] characters at [at] by [text]. */
    class Edit(val at: Int, val length: Int, val text: String)

    fun undo(): Edit? = done.removeLastOrNull()?.let {
        undone.addLast(it)
        open = false
        Edit(it.at, it.added.length, it.removed)
    }

    fun redo(): Edit? = undone.removeLastOrNull()?.let {
        done.addLast(it)
        open = false
        Edit(it.at, it.removed.length, it.added)
    }
}
