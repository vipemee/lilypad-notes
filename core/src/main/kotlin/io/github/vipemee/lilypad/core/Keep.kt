package io.github.vipemee.lilypad.core

import org.json.JSONObject
import java.io.File

/** Previous versions of the files, on the phone: kept before a file is replaced or removed. */
class Versions(
    private val dir: File,
    /** Read at each use: they are settings. */
    private val count: () -> Int,
    private val days: () -> Int,
    private val now: () -> Long = System::currentTimeMillis,
) {
    class Version(val time: Long, val file: File)

    private fun folder(path: String) = File(dir, sha(path))

    /** Newest first. */
    fun list(path: String): List<Version> = folder(path).listFiles().orEmpty()
        .mapNotNull { f -> f.name.toLongOrNull()?.let { Version(it, f) } }.sortedByDescending { it.time }

    @Synchronized fun keep(path: String, data: ByteArray) {
        val kept = list(path)
        if (kept.firstOrNull()?.file?.readBytes()?.contentEquals(data) == true) return
        // Two versions in one millisecond are two versions.
        val time = maxOf(now(), (kept.firstOrNull()?.time ?: 0) + 1)
        writeSafely(File(folder(path), time.toString()), data)
        prune(path)
    }

    private fun prune(path: String) {
        val oldest = now() - days() * 86_400_000L
        list(path).forEachIndexed { i, v -> if (i >= count() || v.time < oldest) v.file.delete() }
    }

    @Synchronized fun rename(from: String, to: String) {
        for (v in list(from).reversed()) {
            folder(to).mkdirs()
            v.file.renameTo(File(folder(to), v.file.name))
        }
        folder(from).delete()
    }
}

/**
 * Pinned notes, shared between the user's phones in `LilyPad/state.json`. Each pin keeps when it was last set:
 * the latest wins.
 */
class Pins(text: String? = null) {
    private class Pin(val on: Boolean, val at: Long)

    /** Notes folder, then path. */
    private val folders = LinkedHashMap<String, LinkedHashMap<String, Pin>>()

    init {
        if (text != null) runCatching {
            val o = JSONObject(text).getJSONObject("folders")
            o.keys().forEach { f ->
                val paths = o.getJSONObject(f)
                paths.keys().forEach { p ->
                    val a = paths.getJSONArray(p)
                    folders.getOrPut(f) { LinkedHashMap() }[p] = Pin(a.getBoolean(0), a.getLong(1))
                }
            }
        }
    }

    fun pinned(folder: String): Set<String> = folders[folder].orEmpty().filter { it.value.on }.keys.toSet()

    fun set(folder: String, path: String, on: Boolean, at: Long) {
        val paths = folders.getOrPut(folder) { LinkedHashMap() }
        val old = paths[path]
        // A change made here always beats what it was made on, whatever the two clocks say.
        paths[path] = Pin(on, maxOf(at, (old?.at ?: 0) + 1))
    }

    fun move(folder: String, from: String, to: String, at: Long) {
        if (from !in pinned(folder)) return
        set(folder, from, false, at)
        set(folder, to, true, at)
    }

    /** Takes in what [other] knows better. */
    fun merge(other: Pins) {
        for ((folder, paths) in other.folders) {
            val mine = folders.getOrPut(folder) { LinkedHashMap() }
            for ((path, pin) in paths) {
                val old = mine[path]
                if (old == null || pin.at > old.at || pin.at == old.at && pin.on) mine[path] = pin
            }
        }
    }

    /** The same with other names for the paths, given their notes folder and path. */
    fun renamed(name: (String, String) -> String): Pins {
        val out = Pins()
        for ((folder, paths) in folders) {
            // One at a time: two that become one are brought together.
            for ((path, pin) in paths) out.merge(Pins().apply { folders[folder] = linkedMapOf(name(folder, path) to pin) })
        }
        return out
    }

    /** Sorted, so that the same pins give the same text. */
    fun toJson(): String {
        val o = JSONObject()
        val out = StringBuilder()
        folders.toSortedMap().forEach { (f, paths) ->
            val j = JSONObject()
            paths.toSortedMap().forEach { (p, pin) -> j.put(p, org.json.JSONArray().put(pin.on).put(pin.at)) }
            o.put(f, j)
        }
        return out.append(JSONObject().put("v", 1).put("folders", o).toString()).toString()
    }

    fun same(other: Pins): Boolean = folders.keys.union(other.folders.keys).all { f ->
        val a = folders[f].orEmpty()
        val b = other.folders[f].orEmpty()
        a.keys == b.keys && a.all { (p, pin) -> b.getValue(p).let { it.on == pin.on && it.at == pin.at } }
    }
}

/** How files the app makes are named, and what other apps' names mean. */
object Names {
    private val RESERVED = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")

    /** A name the user typed, made safe for the server and for computers; null when nothing is left. */
    fun clean(typed: String): String? = typed.replace(RESERVED, "-").trim().trim('.').trim().takeIf { it.isNotEmpty() && it.length <= 200 }

    fun isText(path: String) = Paths.isNote(path) || path.endsWith(".txt", ignoreCase = true)

    private fun split(path: String): Pair<String, String> {
        val name = Paths.name(path)
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) path to "" else path.dropLast(name.length - dot) to name.substring(dot)
    }

    /** [path], or "name (2).ext" and so on until one that is not [taken]. */
    fun free(path: String, taken: (String) -> Boolean): String {
        if (!taken(path)) return path
        val (stem, ext) = split(path)
        var n = 2
        while (taken("$stem ($n)$ext")) n++
        return "$stem ($n)$ext"
    }

    fun conflict(path: String, date: String): String {
        val (stem, ext) = split(path)
        return "$stem (conflict $date)$ext"
    }

    /** LilyPad's own copies, and those of the Nextcloud and Syncthing clients. */
    private val CONFLICT = Regex(
        "( \\((conflict|conflicted copy|conflict copy)\\b[^)]*\\)( \\(\\d+\\))?|_conflict-\\d{8}-\\d{6}|\\.sync-conflict-\\d{8}-\\d{6}(-\\w+)?)",
        RegexOption.IGNORE_CASE,
    )

    fun isConflict(path: String) = CONFLICT.containsMatchIn(split(Paths.name(path)).first)

    /** The file a conflict copy is a copy of. */
    fun original(path: String): String {
        val (stem, ext) = split(Paths.name(path))
        return Paths.join(Paths.parent(path), CONFLICT.replace(stem, "") + ext)
    }
}

/** Where pictures go and how notes point to files. */
object Links {
    /** The nearest "resources" folder from [noteFolder] up; else one next to the note. [folders]: those there are. */
    fun resources(noteFolder: String, folders: Set<String>): String {
        var at = noteFolder
        while (true) {
            val candidate = Paths.join(at, "resources")
            if (candidate in folders) return candidate
            if (at.isEmpty()) return Paths.join(noteFolder, "resources")
            at = Paths.parent(at)
        }
    }

    private fun encode(name: String) = buildString {
        for (c in name) if (c in " %()<>#?\"") append('%').append("%02X".format(c.code)) else append(c)
    }

    /** The link to [target] to write in a note of [folder]. */
    fun relative(folder: String, target: String): String {
        val from = if (folder.isEmpty()) emptyList() else folder.split('/')
        val to = target.split('/')
        var common = 0
        while (common < from.size && common < to.size - 1 && from[common] == to[common]) common++
        return (List(from.size - common) { ".." } + to.drop(common).map { encode(it) }).joinToString("/")
    }

    private val LINK = Regex("(!?\\[[^\\]]*]\\(\\s*)(<[^>]*>|(?:[^()\\n]|\\([^()\\n]*\\))*?)(\\s+\"[^\"]*\")?(\\s*\\))")
    private val FENCE = Regex("^ {0,3}(```|~~~)")

    private val EMBED = Regex("!\\[\\[([^\\[\\]\\n]+)]]")

    /** The files of [files] that [text], a note of [folder], shows or links to. */
    fun targets(text: String, folder: String, files: Set<String>): Set<String> {
        val found = LinkedHashSet<String>()
        var fenced = false
        for (line in Lines.split(text)) {
            if (FENCE.containsMatchIn(line)) fenced = !fenced
            if (fenced) continue
            LINK.findAll(line).forEach { m -> Paths.candidates(folder, m.groupValues[2]).firstOrNull { it in files }?.let { found.add(it) } }
            EMBED.findAll(line).forEach { m -> Paths.wiki(folder, m.groupValues[1], files)?.let { found.add(it) } }
        }
        return found
    }

    /**
     * [text], a note going from [from] to [to], with its links to files of [files] written so that they still
     * lead there. Code blocks are left alone. [moved]: where a file is afterwards, when others move along; a link
     * that still leads there is then left as it is written.
     */
    fun rebase(text: String, from: String, to: String, files: Set<String>, moved: ((String) -> String)? = null): String {
        if (from == to && moved == null) return text
        var fenced = false
        return Lines.split(text).joinToString("") { line ->
            if (FENCE.containsMatchIn(line)) fenced = !fenced
            if (fenced) line else LINK.replace(line) { m ->
                val link = m.groupValues[2]
                val old = Paths.candidates(from, link).firstOrNull { it in files }
                val target = if (old == null || moved == null) old else moved(old)
                val absolute = link.startsWith("/")
                if (target == null || absolute && moved == null || moved != null && target in Paths.candidates(to, link)) m.value else {
                    val anchor = link.removeSuffix(">").let { l -> l.indexOf('#').let { if (it < 0) "" else l.substring(it) } }
                    m.groupValues[1] + relative(to, target) + anchor + m.groupValues[3] + m.groupValues[4]
                }
            }
        }
    }
}
