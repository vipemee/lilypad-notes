package io.github.vipemee.lilypad.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal fun sha(text: String): String = sha(text.toByteArray())

internal fun sha(data: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

/** Whole or not at all. */
fun writeSafely(file: File, data: ByteArray) {
    file.parentFile!!.mkdirs()
    val temp = File(file.parentFile, file.name + ".tmp")
    temp.writeBytes(data)
    try {
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: IOException) {
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

/**
 * What was changed on this phone and is not on the server yet: kept apart from the copy of the server's folder,
 * with for each changed file the version it started from. Paths are relative to the notes folder.
 */
class Journal(private val dir: File, private val now: () -> Long = System::currentTimeMillis) {
    /** [tag]: the server version the change started from; null for a new file, "" when not known. */
    class Dirty(val tag: String?, val time: Long, val count: Long)

    private val dirty = LinkedHashMap<String, Dirty>()
    /** Deleted here: path to the server version that was deleted. */
    private val gone = LinkedHashMap<String, String>()
    /** Where a file is now, to where the server has it. In the order they are to be done. */
    private val moves = LinkedHashMap<String, String>()
    private val folders = LinkedHashSet<String>()
    /** Folders deleted here with all they held; their files are in [gone] too. */
    private val goneFolders = LinkedHashSet<String>()
    /**
     * Folders renamed or moved here, from where to where, in the order they are to be done. Their files are in
     * [moves] too: this only lets the server do it in one go.
     */
    private val folderMoves = ArrayList<Pair<String, String>>()
    private var count = 0L
    private val state = File(dir, "journal.json")

    init {
        if (state.exists()) {
            val o = JSONObject(state.readText())
            count = o.getLong("count")
            val d = o.getJSONArray("dirty")
            for (i in 0 until d.length()) d.getJSONObject(i).let {
                dirty[it.getString("p")] = Dirty(if (it.has("t")) it.getString("t") else null, it.getLong("at"), it.getLong("n"))
            }
            val g = o.getJSONArray("gone")
            for (i in 0 until g.length()) g.getJSONObject(i).let { gone[it.getString("p")] = it.getString("t") }
            val m = o.getJSONArray("moves")
            for (i in 0 until m.length()) m.getJSONObject(i).let { moves[it.getString("to")] = it.getString("from") }
            val f = o.getJSONArray("folders")
            for (i in 0 until f.length()) folders.add(f.getString(i))
            val gf = o.optJSONArray("goneFolders") ?: JSONArray()
            for (i in 0 until gf.length()) goneFolders.add(gf.getString(i))
            val fm = o.optJSONArray("folderMoves") ?: JSONArray()
            for (i in 0 until fm.length()) fm.getJSONObject(i).let { folderMoves.add(it.getString("from") to it.getString("to")) }
        }
    }

    private fun save() {
        val o = JSONObject().put("count", count)
        o.put("dirty", JSONArray().also { a ->
            dirty.forEach { (p, d) -> a.put(JSONObject().put("p", p).put("at", d.time).put("n", d.count).also { j -> d.tag?.let { j.put("t", it) } }) }
        })
        o.put("gone", JSONArray().also { a -> gone.forEach { (p, t) -> a.put(JSONObject().put("p", p).put("t", t)) } })
        o.put("moves", JSONArray().also { a -> moves.forEach { (to, from) -> a.put(JSONObject().put("to", to).put("from", from)) } })
        o.put("folders", JSONArray(folders.toList()))
        o.put("goneFolders", JSONArray(goneFolders.toList()))
        o.put("folderMoves", JSONArray().also { a -> folderMoves.forEach { (from, to) -> a.put(JSONObject().put("from", from).put("to", to)) } })
        writeSafely(state, o.toString().toByteArray())
    }

    private fun contentFile(path: String) = File(dir, "files/${sha(path)}")
    private fun baseFile(path: String) = File(dir, "base/${sha(path)}")
    /** What was tried to be sent for [path] with no answer yet: named by what was sent, holding what it was made from. */
    private fun triedDir(path: String) = File(dir, "tried/${sha(path)}")

    private fun read(file: File): ByteArray? = if (file.isFile) file.readBytes() else null

    @get:Synchronized val isEmpty: Boolean get() = dirty.isEmpty() && gone.isEmpty() && moves.isEmpty() && folders.isEmpty() && goneFolders.isEmpty() && folderMoves.isEmpty()

    /** How many files have something not sent. */
    @get:Synchronized val pending: Int get() = (dirty.keys + gone.keys + moves.keys).size

    @Synchronized fun dirty(): Map<String, Dirty> = LinkedHashMap(dirty)
    @Synchronized fun gone(): Map<String, String> = LinkedHashMap(gone)
    @Synchronized fun moves(): Map<String, String> = LinkedHashMap(moves)
    @Synchronized fun folders(): List<String> = folders.toList()
    @Synchronized fun goneFolders(): List<String> = goneFolders.toList()
    @Synchronized fun folderMoves(): List<Pair<String, String>> = folderMoves.toList()

    /** Whether [path] has something that is not on the server. */
    @Synchronized fun unsent(path: String) = path in dirty || path in moves

    /** Where the server has the file that is now at [path]. */
    @Synchronized fun origin(path: String): String = moves[path] ?: path

    @Synchronized fun content(path: String): ByteArray? = if (path in dirty) read(contentFile(path)) else null
    @Synchronized fun contentFileOf(path: String): File? = if (path in dirty) contentFile(path) else null
    @Synchronized fun base(path: String): ByteArray? = read(baseFile(path))

    private fun put(path: String, data: ByteArray, tag: String?) {
        writeSafely(contentFile(path), data)
        dirty[path] = Dirty(tag, now(), ++count)
    }

    private fun clean(path: String) {
        dirty.remove(path)
        contentFile(path).delete()
        baseFile(path).delete()
        triedDir(path).deleteRecursively()
    }

    /**
     * [path] now holds [data]. [server] is the copy the phone had before, of the version [tag]. A file put back
     * as it was is not a change.
     */
    @Synchronized fun edit(path: String, data: ByteArray, server: ByteArray?, tag: String?) {
        val old = dirty[path]
        if (old != null) {
            if (old.tag != null && base(path)?.contentEquals(data) == true) clean(path) else put(path, data, old.tag)
        } else {
            if (server != null && server.contentEquals(data)) return
            if (server != null) writeSafely(baseFile(path), server)
            put(path, data, if (server == null) null else tag ?: "")
        }
        save()
    }

    @Synchronized fun create(path: String, data: ByteArray) {
        baseFile(path).delete()
        put(path, data, null)
        save()
    }

    @Synchronized fun addFolder(path: String) {
        if (folders.add(path)) save()
    }

    @Synchronized fun folderMade(path: String) {
        if (folders.remove(path)) save()
    }

    /** [tag] is the server version of the file, when the server has it. */
    @Synchronized fun delete(path: String, tag: String?) {
        remove(path, tag)
        save()
    }

    /** [files]: all that is shown in [folder], with the server version of each as for [delete]. */
    @Synchronized fun deleteFolder(folder: String, files: Map<String, String?>) {
        files.forEach { (path, tag) -> remove(path, tag) }
        folders.removeAll { Paths.within(it, folder) }
        // Told by the names the server has, as the files are: a folder renamed here first is still at its old place.
        val there = LinkedHashSet<String>()
        there.add(originFolder(folder))
        folderMoves.filter { Paths.within(it.second, folder) }.forEach { there.add(it.first) }
        folderMoves.removeAll { Paths.within(it.second, folder) }
        for (gone in there) {
            goneFolders.removeAll { Paths.within(it, gone) }
            goneFolders.add(gone)
        }
        save()
    }

    /** Where the server has the folder that is now at [path]. */
    private fun originFolder(path: String): String =
        folderMoves.asReversed().fold(path) { at, (from, to) -> if (Paths.within(at, to)) Paths.rehome(at, to, from) else at }

    /** [files]: all that is shown in the folder [from]. */
    @Synchronized fun moveFolder(from: String, to: String, files: Collection<String>) {
        if (from == to) return
        files.forEach { shift(it, Paths.rehome(it, from, to)) }
        val made = folders.filter { Paths.within(it, from) }
        folders.removeAll(made.toSet())
        made.forEach { folders.add(Paths.rehome(it, from, to)) }
        folderMoves.add(from to to)
        save()
    }

    /**
     * The server moved the folder [from] to [to] with all it held. Or [whole] is false: it could not, the files
     * go one by one, and the folder is then to go too if it is [left] on the server.
     */
    @Synchronized fun folderMoved(from: String, to: String, whole: Boolean, left: Boolean = false) {
        folderMoves.remove(from to to)
        if (whole) {
            fun there(path: String) = if (Paths.within(path, from)) Paths.rehome(path, from, to) else path
            val files = moves.entries.map { it.key to there(it.value) }
            moves.clear()
            files.forEach { (at, origin) -> if (at != origin) moves[at] = origin }
            val deleted = gone.entries.map { there(it.key) to it.value }
            gone.clear()
            deleted.forEach { (path, tag) -> gone[path] = tag }
            val folders = goneFolders.map { there(it) }
            goneFolders.clear()
            goneFolders.addAll(folders)
        } else if (left) {
            goneFolders.add(from)
        }
        save()
    }

    /** The deletion of [folder] is done, or given up; [all]: that of its files is done too. */
    @Synchronized fun folderDeleted(folder: String, all: Boolean) {
        goneFolders.remove(folder)
        if (all) {
            for (path in gone.keys.filter { Paths.within(it, folder) }) {
                gone.remove(path)
                clean(path)
            }
        }
        save()
    }

    private fun remove(path: String, tag: String?) {
        val from = moves.remove(path)
        val there = from ?: path
        val isNew = from == null && dirty[path]?.let { it.tag == null } == true
        if (isNew) {
            clean(path)
        } else {
            if (from != null && path in dirty) rename(path, from)
            gone[there] = tag ?: ""
        }
    }

    /** A deletion not sent yet is given up: the file is wanted again. */
    @Synchronized fun undelete(path: String) {
        if (gone.remove(path) != null) save()
    }

    private fun rename(from: String, to: String) {
        val d = dirty.remove(from) ?: return
        writeSafely(contentFile(to), contentFile(from).readBytes())
        read(baseFile(from))?.let { writeSafely(baseFile(to), it) } ?: baseFile(to).delete()
        contentFile(from).delete()
        baseFile(from).delete()
        triedDir(to).deleteRecursively()
        triedDir(from).renameTo(triedDir(to))
        dirty[to] = d
    }

    @Synchronized fun move(from: String, to: String) {
        if (from == to) return
        shift(from, to)
        save()
    }

    private fun shift(from: String, to: String) {
        val isNew = from !in moves && dirty[from]?.let { it.tag == null } == true
        if (!isNew) {
            val origin = moves.remove(from) ?: from
            if (origin != to) moves[to] = origin
        }
        rename(from, to)
    }

    /** The move to [to] is done, or given up: the server has the file at [to], or nowhere. */
    @Synchronized fun moved(to: String) {
        if (moves.remove(to) != null) save()
    }

    /** The server already has a file where [to] was to go: it goes to [other] instead. */
    @Synchronized fun retarget(to: String, other: String) {
        val origin = moves.remove(to) ?: return
        moves[other] = origin
        rename(to, other)
        save()
    }

    /** The file of [path] is not on the server any more: what was changed here will be a new file. */
    @Synchronized fun orphan(path: String) {
        moves.remove(path)
        dirty[path]?.let { dirty[path] = Dirty(null, it.time, it.count) }
        save()
    }

    /**
     * [held], made from the change [from] of [path], is about to be sent. The server may take it without the phone
     * hearing of it (screen off, network gone): [recall] then tells it from what someone else wrote.
     */
    @Synchronized fun trying(path: String, from: ByteArray, held: ByteArray) {
        val dir = triedDir(path)
        val file = File(dir, sha(held))
        writeSafely(file, from)
        dir.listFiles().orEmpty().filter { it != file }.sortedByDescending { it.lastModified() }.drop(TRIED - 1).forEach { it.delete() }
    }

    /** Whether [theirs], found on the server, was sent by this phone: the change of [path] then starts from there. */
    @Synchronized fun recall(path: String, theirs: ByteArray): Boolean {
        val d = dirty[path] ?: return false
        val from = read(File(triedDir(path), sha(theirs))) ?: return false
        writeSafely(baseFile(path), from)
        dirty[path] = Dirty("", d.time, d.count)
        save()
        return true
    }

    /**
     * The version of [path] made from [sent] is on the server. When it was changed again meanwhile, that change
     * stays, started from [sent]; [tag] is the server version that holds exactly [sent], "" otherwise.
     */
    @Synchronized fun sent(path: String, sent: ByteArray, tag: String) {
        val d = dirty[path] ?: return
        if (content(path)?.contentEquals(sent) != false) {
            clean(path)
        } else {
            writeSafely(baseFile(path), sent)
            triedDir(path).deleteRecursively()
            dirty[path] = Dirty(tag, d.time, d.count)
        }
        gone[path]?.let { gone[path] = tag }
        save()
    }

    /** The changes of [path] become a new file at [copy]; [path] takes the server's again. */
    @Synchronized fun split(path: String, copy: String) {
        val data = content(path) ?: return
        clean(path)
        put(copy, data, null)
        save()
    }

    /** The deletion of [path] is done, or given up. */
    @Synchronized fun deleted(path: String) {
        if (gone.remove(path) != null) {
            clean(path)
            save()
        }
    }

    /** The server's listing as it looks with these changes: what the screens show. */
    @Synchronized fun view(items: Map<String, Item>): Map<String, Item> {
        val out = LinkedHashMap(items)
        // One that still holds something comes back below.
        out.values.filter { item -> item.isFolder && goneFolders.any { Paths.within(item.path, it) } }.forEach { out.remove(it.path) }
        val moved = moves.mapNotNull { (to, from) -> out[from]?.let { to to it } }
        moves.values.forEach { out.remove(it) }
        moved.forEach { (to, item) -> out[to] = item.copy(path = to) }
        for ((path, d) in dirty) {
            val item = out[path] ?: Item(path, false, "", d.time, d.time)
            out[path] = item.copy(modified = d.time, have = "local:${d.count}")
        }
        gone.keys.forEach { if (it !in moves) out.remove(it) }
        for ((from, to) in folderMoves) {
            for (item in out.values.filter { it.isFolder && Paths.within(it.path, from) }) {
                out.remove(item.path)
                Paths.rehome(item.path, from, to).let { out[it] = item.copy(path = it) }
            }
        }
        for (path in folders + out.keys.toList()) {
            var folder = if (path in folders) path else Paths.parent(path)
            while (folder.isNotEmpty() && out[folder]?.isFolder != true) {
                out[folder] = Item(folder, true, "", 0, 0)
                folder = Paths.parent(folder)
            }
        }
        return out
    }

    private companion object {
        /** How many unanswered sendings of one file are remembered. */
        const val TRIED = 5
    }
}
