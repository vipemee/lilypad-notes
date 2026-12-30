package io.github.vipemee.lilypad.core

import java.io.IOException

/** The server has another version than the one the change started from, or a file where none was expected. */
class Changed : IOException("changed on the server")

/**
 * The server's notes folder, to be changed. There is no way here to delete: [trash] moves to the app's trash.
 * Every change says which version it replaces.
 */
interface NotesServer : NotesSource {
    /**
     * Replaces the version [tag] of [path] and no other; null: only if there is no file yet. Throws [Changed].
     * Returns the new version tag, or null when the server does not tell.
     */
    fun put(path: String, data: ByteArray, tag: String?): String?
    /** Never over another file: [Changed] then. */
    fun move(from: String, to: String)
    /** Whether [move] can do it. If not, the server needs other contents there: they are read and written again. */
    fun whole(from: String, to: String): Boolean = true
    /** No error when it is there already. */
    fun mkdir(folder: String)
    fun trash(path: String)
}

class PushResult(
    var sent: Int = 0,
    /** Copies made because both sides changed the same lines. */
    val conflicts: MutableList<String> = ArrayList(),
    /** Deleted here but changed on the server: kept. */
    val kept: MutableList<String> = ArrayList(),
    /** Deleted on the server but changed here: put back. */
    val restored: MutableList<String> = ArrayList(),
    var failed: Int = 0,
)

/**
 * Sends the [journal] to the server, after a [Sync] has brought [state] up to date. A file is only replaced in
 * the version the change started from; a newer one is merged with it, or both are kept.
 */
class Push(
    private val server: NotesServer,
    private val journal: Journal,
    private val state: SyncState,
    private val mirror: Mirror,
    private val versions: Versions,
    /** For the name of a conflict copy: "2026-12-27". */
    private val today: String,
    private val cancelled: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
    private val progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    private val failure: (Exception) -> Unit = {},
) {
    private val failures = Failures()
    private var done = 0
    private var total = 0

    private val result = PushResult()

    private fun step(work: () -> Unit) {
        if (cancelled()) throw Cancelled()
        try {
            work()
            failures.succeeded()
        } catch (e: Cancelled) {
            throw e
        } catch (e: Changed) {
            result.failed++ // the next sync sees the newer version
            failure(e)
        } catch (e: IOException) {
            result.failed++
            failure(e)
            if (failures.failed(e)) throw e
        } catch (e: SecurityException) {
            result.failed++
            failure(e)
        }
        done = minOf(done + 1, total)
        progress(done, total)
    }

    fun run(): PushResult {
        total = journal.folders().size + journal.folderMoves().size + journal.pending
        // First, so that a folder made again under the same name is a new one.
        foldersToTrash()
        // Before the new folders: one may have the name another had.
        for ((from, to) in journal.folderMoves()) step { moveFolder(from, to) }
        for (folder in journal.folders()) step {
            mkdirs(folder)
            journal.folderMade(folder)
        }
        for ((to, from) in journal.moves()) step { move(from, to) }
        val stillToMove = journal.moves().keys
        for (path in journal.dirty().keys) if (path !in stillToMove) step { send(path) }
        foldersToTrash()
        for ((path, tag) in journal.gone()) step { delete(path, tag) }
        // What could not go whole: without its files the folder goes, with one that was kept it stays.
        for (folder in journal.goneFolders()) {
            if (!ready(folder) || journal.gone().keys.any { Paths.within(it, folder) }) continue
            step { if (!trashFolder(folder)) journal.folderDeleted(folder, all = false) }
        }
        return result
    }

    /** Whether nothing the server has in [folder] waits to be changed or moved out first. */
    private fun ready(folder: String) =
        journal.dirty().none { (path, change) -> change.tag != null && Paths.within(path, folder) } &&
            journal.moves().values.none { Paths.within(it, folder) }

    private fun foldersToTrash() {
        for (folder in journal.goneFolders()) if (ready(folder)) step { trashFolder(folder) }
    }

    /** In one go, only when every file in it is in the version that was deleted; false otherwise. */
    private fun trashFolder(folder: String): Boolean {
        val gone = journal.gone()
        val files = state.items.values.filter { !it.isFolder && Paths.within(it.path, folder) }
        if (files.any { gone[it.path] != it.tag }) return false
        if (state.items[folder]?.isFolder == true) server.trash(folder)
        for (file in files) {
            mirror.read(file.path)?.let { versions.keep(file.path, it) }
            mirror.delete(file.path)
        }
        state.items.keys.filter { Paths.within(it, folder) }.forEach { state.items.remove(it) }
        journal.folderDeleted(folder, all = true)
        result.sent += files.size
        return true
    }

    private fun mkdirs(folder: String) {
        if (folder.isEmpty()) return
        var path = ""
        for (part in folder.split('/')) {
            path = Paths.join(path, part)
            if (state.items[path]?.isFolder != true) {
                server.mkdir(path)
                state.items[path] = Item(path, true, "", 0, 0)
            }
        }
    }

    private fun taken(path: String): Boolean =
        path in state.items || path in journal.dirty() || path in journal.moves() || path in journal.gone()

    /** In one go, with what the phone may not know of; when the server cannot, its files follow one by one. */
    private fun moveFolder(from: String, to: String) {
        val there = state.items[from]?.isFolder == true
        if (!there || to in state.items || !server.whole(from, to)) return journal.folderMoved(from, to, whole = false, left = there)
        mkdirs(Paths.parent(to))
        try {
            server.move(from, to)
        } catch (e: Changed) {
            return journal.folderMoved(from, to, whole = false, left = true)
        }
        val items = state.items.values.filter { Paths.within(it.path, from) }
        fun home(item: Item) = Paths.rehome(item.path, from, to)
        for (item in items) if (!item.isFolder) mirror.read(item.path)?.let { mirror.write(home(item), it) }
        journal.folderMoved(from, to, whole = true)
        for (item in items) {
            state.items.remove(item.path)
            state.items[home(item)] = item.copy(path = home(item))
            if (!item.isFolder) mirror.delete(item.path)
        }
        result.sent += items.count { !it.isFolder }
    }

    private fun move(from: String, to: String) {
        val item = state.items[from]
        if (item == null) return journal.orphan(to)
        mkdirs(Paths.parent(to))
        var target = to
        val tag = try {
            place(from, target, item)
        } catch (e: Changed) {
            target = Names.free(to) { taken(it) }
            place(from, target, item).also { journal.retarget(to, target) }
        }
        journal.moved(target)
        versions.rename(from, target)
        state.items.remove(from)
        val data = mirror.read(from)
        if (data != null) {
            mirror.write(target, data)
            mirror.delete(from)
        }
        state.items[target] = if (tag == item.tag) item.copy(path = target) else item.copy(path = target, tag = tag, have = tag.takeIf { data != null && item.have == item.tag })
        result.sent++
    }

    /** Returns the version tag it has there. */
    private fun place(from: String, to: String, item: Item): String {
        if (server.whole(from, to)) {
            server.move(from, to)
            return item.tag
        }
        val data = server.get(from)
        val tag = try {
            server.put(to, data, null) ?: ""
        } catch (e: Changed) {
            // Written before an interruption, or another file.
            if (!server.get(to).contentEquals(data)) throw e
            ""
        }
        server.trash(from)
        return tag
    }

    private fun send(path: String) {
        val change = journal.dirty()[path] ?: return
        val data = journal.content(path) ?: return
        val item = state.items[path]?.takeIf { !it.isFolder }
        if (item == null) {
            mkdirs(Paths.parent(path))
            if (change.tag != null) result.restored.add(path)
            upload(path, data, null)
            return
        }
        if (change.tag != null && change.tag == item.tag) {
            journal.base(path)?.let { versions.keep(path, it) }
            upload(path, data, item.tag)
            return
        }
        // The server's version is not the one the change started from.
        val theirs = server.get(path)
        // Unless this phone sent it, and never heard that it arrived.
        val own = journal.recall(path, theirs)
        val base = journal.base(path)
        if (theirs.contentEquals(data)) {
            done(path, data, data, item.tag)
            return
        }
        versions.keep(path, theirs)
        if (base != null && theirs.contentEquals(base)) {
            upload(path, data, item.tag)
            return
        }
        val merged = if (base != null && Names.isText(path)) merge(base, data, theirs) else null
        if (merged != null) {
            versions.keep(path, data)
            journal.trying(path, data, merged)
            val tag = server.put(path, merged, item.tag)
            done(path, data, merged, tag)
            return
        }
        if (change.tag == null && !own) {
            // A new file never takes the place of another.
            val copy = Names.free(Names.conflict(path, today)) { taken(it) }
            journal.split(path, copy)
            result.conflicts.add(copy)
            mirror.write(path, theirs)
            state.items[path] = item.copy(have = item.tag)
            send(copy)
            return
        }
        // The note keeps the text of this phone, where it may still be typed in: what is typed next would
        // otherwise be one more conflict. The copy first: both texts are then safe, whatever happens next.
        result.conflicts.add(aside(path, theirs))
        upload(path, data, item.tag)
    }

    /** Puts [theirs], the server's version of [path], in a conflict copy; the one there is, if it holds just that. */
    private fun aside(path: String, theirs: ByteArray): String {
        fun holds(copy: String) = copy in state.items && copy !in journal.dirty() && copy !in journal.gone() && mirror.read(copy)?.contentEquals(theirs) == true
        val copy = Names.free(Names.conflict(path, today)) { taken(it) && !holds(it) }
        if (copy in state.items) return copy
        val tag = server.put(copy, theirs, null)
        mirror.write(copy, theirs)
        val at = now()
        state.items[copy] = Item(copy, false, tag ?: "", at, at, have = tag)
        return copy
    }

    /** Null when a side is not text, or both changed the same lines. */
    private fun merge(base: ByteArray, ours: ByteArray, theirs: ByteArray): ByteArray? {
        val (b, o, t) = listOf(base, ours, theirs).map { Editable.decode(it) ?: return null }
        return Lines.merge(b, o, t)?.toByteArray()
    }

    private fun upload(path: String, data: ByteArray, replacing: String?) {
        if (Names.isText(path)) journal.trying(path, data, data)
        val tag = server.put(path, data, replacing)
        done(path, data, data, tag)
    }

    /** [server] now holds [held], made from the change [from]. */
    private fun done(path: String, from: ByteArray, held: ByteArray, tag: String?) {
        val old = state.items[path]
        mirror.write(path, held)
        val at = now()
        // Without a tag, the next sync reads the file again.
        state.items[path] = Item(path, false, tag ?: "", at, old?.created ?: at, have = tag)
        journal.sent(path, from, if (from.contentEquals(held)) tag ?: "" else "")
        result.sent++
    }

    private fun delete(path: String, tag: String) {
        if (path in journal.dirty()) return // its last text is to go to the trash with it: next time
        val item = state.items[path]?.takeIf { !it.isFolder } ?: return journal.deleted(path)
        if (item.tag != tag) {
            result.kept.add(path)
            return journal.deleted(path)
        }
        mirror.read(path)?.let { versions.keep(path, it) }
        server.trash(path)
        state.items.remove(path)
        mirror.delete(path)
        journal.deleted(path)
        result.sent++
    }
}
