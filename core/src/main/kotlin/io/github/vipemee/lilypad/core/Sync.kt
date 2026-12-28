package io.github.vipemee.lilypad.core

import org.json.JSONObject
import java.io.IOException

/** A file or folder as the server lists it. [modified] in milliseconds, 0 when unknown. */
class Remote(val name: String, val tag: String, val isFolder: Boolean, val modified: Long)

/**
 * The server's notes folder. It can only be read: there is no way here to change anything on the server.
 * Paths are relative to the notes folder.
 */
interface NotesSource {
    /** Direct children; empty when the folder does not exist. */
    fun list(folder: String): List<Remote>
    fun get(path: String): ByteArray
}

/** The file is bigger than the app accepts: it is left out, and asked again when it changes. */
class TooLarge : IOException("file too large")

/** The copy of the notes folder in the app's private storage. */
interface Mirror {
    fun write(path: String, data: ByteArray)
    fun delete(path: String)
    fun exists(path: String): Boolean
    fun read(path: String): ByteArray?
}

/** What is known of one file or folder of the server. */
data class Item(
    val path: String,
    val isFolder: Boolean,
    val tag: String,
    val modified: Long,
    /** The server date when the app saw the file first. */
    val created: Long,
    /** The version of the content in the mirror; null when there is none. */
    val have: String? = null,
)

/** Saved between runs as one JSON text. */
class SyncState(val items: MutableMap<String, Item> = LinkedHashMap()) {
    fun toJson(): String {
        val o = JSONObject()
        items.values.forEach { i ->
            val j = JSONObject().put("t", i.tag).put("m", i.modified).put("c", i.created)
            if (i.isFolder) j.put("d", true)
            i.have?.let { j.put("h", it) }
            o.put(i.path, j)
        }
        return o.toString()
    }

    companion object {
        fun fromJson(text: String): SyncState {
            val o = JSONObject(text)
            val state = SyncState()
            o.keys().forEach { path ->
                val j = o.getJSONObject(path)
                state.items[path] = Item(
                    path, j.optBoolean("d"), j.getString("t"), j.getLong("m"), j.getLong("c"),
                    if (j.has("h")) j.getString("h") else null,
                )
            }
            return state
        }
    }
}

class SyncResult(
    /** Files written to the mirror. */
    val written: List<String>,
    /** Files no longer on the server, removed from the mirror. */
    val removed: List<String>,
    /** Files that could not be read this time. */
    val failed: Int,
    val tooLarge: Int,
    /** The server showed nothing at all while the phone has notes: nothing was removed. */
    val emptyRemote: Boolean,
    /** Too many notes would go: nothing was changed, and the user is asked. How many. */
    val stopped: Int = 0,
)

class Cancelled : IOException("cancelled")

/**
 * Server to phone; what was changed on the phone is kept apart ([Journal]) and sent by [Push]. Folder version tags
 * change with anything below them, so an unchanged folder is not listed again unless [full]. [state] is only changed, and [save]d, once the whole tree was listed:
 * a failed or interrupted listing changes nothing. Up to [parallel] folders are listed, or files read, at once.
 */
class Sync(
    private val source: NotesSource,
    private val mirror: Mirror,
    private val state: SyncState,
    /** Whether a file that is not a note is kept for offline reading now. Notes always are. */
    private val wanted: (String) -> Boolean,
    private val save: (SyncState) -> Unit,
    /** Checked before each step. */
    private val cancelled: () -> Boolean = { false },
    private val maxDepth: Int = 32,
    /**
     * Asked with the notes that are gone from the server, before anything changes: how many would be removed
     * in all, or 0 to go on.
     */
    private val stop: (gone: List<String>) -> Int = { 0 },
    /** Files read so far, of those to read. */
    private val progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    private val failure: (Exception) -> Unit = {},
    private val parallel: Int = 1,
) {
    private fun check() {
        if (cancelled()) throw Cancelled()
    }

    fun run(full: Boolean = false): SyncResult {
        val listed = LinkedHashMap<String, Item>()
        val children = state.items.values.groupBy { Paths.parent(it.path) }

        fun reuse(folder: String) {
            for (item in children[folder].orEmpty()) {
                listed[item.path] = item
                if (item.isFolder) reuse(item.path)
            }
        }

        // Level by level, the folders of one level side by side.
        var level = listOf("")
        var depth = 0
        while (level.isNotEmpty()) {
            check()
            val below = ArrayList<String>()
            inOrder(level, parallel, source::list) { folder, children ->
                check()
                for (r in children()) {
                    if (!Paths.isSafeName(r.name) || Paths.isHidden(r.name)) continue
                    val path = Paths.join(folder, r.name)
                    val old = state.items[path]?.takeIf { it.isFolder == r.isFolder }
                    val item = Item(
                        path, r.isFolder, r.tag, r.modified,
                        created = old?.created ?: r.modified,
                        have = old?.have,
                    )
                    listed[path] = item
                    if (r.isFolder && depth < maxDepth) {
                        if (!full && old != null && r.tag.isNotEmpty() && old.tag == r.tag) reuse(path) else below.add(path)
                    }
                }
                true
            }
            level = below
            depth++
        }

        if (listed.isEmpty() && state.items.values.any { !it.isFolder }) {
            return SyncResult(emptyList(), emptyList(), 0, 0, emptyRemote = true)
        }

        check()
        val removed = state.items.values.filter { !it.isFolder && listed[it.path]?.isFolder != false }.map { it.path }
        val stopped = stop(removed.filter { Paths.isNote(it) })
        if (stopped > 0) return SyncResult(emptyList(), emptyList(), 0, 0, emptyRemote = false, stopped = stopped)
        removed.forEach { mirror.delete(it) }
        state.items.clear()
        state.items.putAll(listed)
        save(state)

        val written = ArrayList<String>()
        var failed = 0
        var tooLarge = 0
        var sinceSave = 0
        var done = 0
        val failures = Failures()
        // Notes first: they are what an interrupted first sync should leave behind.
        val missing = state.items.values
            .filter { !it.isFolder && (it.have != it.tag || !mirror.exists(it.path)) && (Paths.isNote(it.path) || wanted(it.path)) }
            .sortedBy { !Paths.isNote(it.path) }
        // Pictures can be large: fewer of them are held in memory at once.
        val (notes, others) = missing.partition { Paths.isNote(it.path) }
        fun read(items: List<Item>, atOnce: Int) = inOrder(items, atOnce, { source.get(it.path) }) { item, content ->
            check()
            try {
                val data = content()
                check()
                mirror.write(item.path, data)
                state.items[item.path] = item.copy(have = item.tag)
                written.add(item.path)
                failures.succeeded()
            } catch (e: Cancelled) {
                throw e
            } catch (e: TooLarge) {
                tooLarge++
            } catch (e: IOException) {
                failed++
                failure(e)
                if (failures.failed(e)) throw e
            } catch (e: SecurityException) {
                failed++
                failure(e)
            }
            progress(++done, missing.size)
            if (++sinceSave >= 10) {
                save(state)
                sinceSave = 0
            }
            true
        }
        try {
            read(notes, parallel)
            read(others, minOf(parallel, 2))
        } finally {
            if (!cancelled()) save(state)
        }
        return SyncResult(written, removed, failed, tooLarge, emptyRemote = false)
    }
}
