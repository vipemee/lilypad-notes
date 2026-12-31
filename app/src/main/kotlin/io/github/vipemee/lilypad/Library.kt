package io.github.vipemee.lilypad

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import io.github.vipemee.lilypad.core.Cancelled
import io.github.vipemee.lilypad.core.Editable
import io.github.vipemee.lilypad.core.Item
import io.github.vipemee.lilypad.core.Journal
import io.github.vipemee.lilypad.core.FolderKey
import io.github.vipemee.lilypad.core.Links
import io.github.vipemee.lilypad.core.LockBook
import io.github.vipemee.lilypad.core.LockedNotes
import io.github.vipemee.lilypad.core.Marker
import io.github.vipemee.lilypad.core.Mirror
import io.github.vipemee.lilypad.core.Names
import io.github.vipemee.lilypad.core.Note
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Push
import io.github.vipemee.lilypad.core.Removals
import io.github.vipemee.lilypad.core.PushResult
import io.github.vipemee.lilypad.core.Sync
import io.github.vipemee.lilypad.core.SyncResult
import io.github.vipemee.lilypad.core.SyncState
import io.github.vipemee.lilypad.core.Tasks
import io.github.vipemee.lilypad.core.Versions
import io.github.vipemee.lilypad.core.writeSafely
import io.github.vipemee.pond.Cloud
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** The keys on the phone cannot be read: nothing is sent, since it could go in plain text. */
private class LocksUnreadable : IOException("keys unreadable")

/** A file as read to be changed: the change is made from it, whatever happens meanwhile. */
class Opened(val data: ByteArray, val tag: String)

/**
 * The copy of the notes folder in the app's private storage, the changes made on the phone, and what brings
 * the two and the server together. The screens only read and change these. Syncs and clearing run one at a
 * time on one thread.
 */
class Library(private val context: Context) {
    private val mirrorDir = File(context.filesDir, "notes")
    /** Pictures and attachments fetched when a note was opened, named after their version. */
    private val openedDir = File(context.filesDir, "opened")
    private val stateFile = AtomicFile(File(context.filesDir, "sync.json"))
    val index = Index(context)

    private val io = Executors.newSingleThreadExecutor()
    /** Its own: a computer being paired does not wait for the end of a sync. */
    private val teller = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Grows with each clearing: what started before must write nothing more. */
    @Volatile private var generation = 0
    private val writing = Any()

    /** The server's listing as last saved. */
    @Volatile private var server: Map<String, Item> = loadState().items.toMap()

    private val indexer = Executors.newSingleThreadExecutor()

    private var journalOwner: String? = null
    private var journalCache: Journal? = null

    private fun key(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }

    /**
     * What is not sent yet, for the account and folder the copy is of; kept through a sign-out, for the same
     * account and folder. Null before a first sign-in.
     */
    val journal: Journal?
        @Synchronized get() {
            val owner = prefs(context).getString("owner", null) ?: return null
            if (owner != journalOwner) {
                journalCache = Journal(File(context.filesDir, "pending/${key(owner)}"))
                journalOwner = owner
            }
            return journalCache
        }

    private val versionsDir = File(context.filesDir, "versions")
    val versions = Versions(versionsDir, { Setting.VERSIONS_KEPT.get(context) }, { Setting.VERSIONS_DAYS.get(context) })

    /** The previous versions of the other folders used on this phone. */
    private val asideDir = File(context.filesDir, "versions-of")

    /** The notes folder of the copy on the phone; null without one. */
    val copyOf: String? get() = prefs(context).getString("owner", null)?.substringAfterLast('\n')

    private fun ownerFor(folder: String) = context.app.pond.account?.let { "${it.server}\n${it.login}\n$folder" }

    /** The server's files with the changes of the phone: what the screens show. */
    @Volatile var items: Map<String, Item> = journal?.view(server) ?: server
        private set

    private fun refreshItems() {
        items = journal?.view(server) ?: server
    }

    /** Files done of those to do, in what runs now: the sync's, and the shared folders'. */
    @Volatile var progress: Pair<Int, Int>? = null
        private set
    @Volatile var sharing: Pair<Int, Int>? = null
        private set

    /** Files of shared folders that the last round could not exchange. */
    @Volatile var shareFailed = 0

    fun sharing(done: Int, total: Int) {
        sharing = if (done < total) done to total else null
        changed()
    }

    private fun step(done: Int, total: Int) {
        progress = if (done < total) done to total else null
        changed()
    }

    /** Whether the last sync read the whole notes folder, so that what is not listed is really not there. */
    @Volatile var complete = false
        private set

    /** How many notes a sync would have removed, when it stopped to ask; 0 otherwise. */
    @Volatile var stopped = 0
        private set

    @Volatile var syncing = false
        private set

    /** Whether it is time to list every folder again, also those whose version tag says nothing changed in them. */
    val fullDue: Boolean
        get() = System.currentTimeMillis() - prefs(context).getLong(FULL_AT, 0) !in 0 until Setting.FULL_CHECK_HOURS.get(context) * 3_600_000L

    /** When the last sync ended well; 0 after a start or a clearing. */
    @Volatile var syncedAt = 0L
        private set

    /** What the last sync has to tell the user; null when all went well. */
    @Volatile var problem: String? = null
        private set

    private val listeners = LinkedHashSet<() -> Unit>()

    /** Called on the main thread after each change. Main thread only, as [unlisten]. */
    fun listen(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun unlisten(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Something the screens show has changed. */
    fun touch() = changed()

    private fun changed() {
        main.post { listeners.toList().forEach { it() } }
    }

    private fun loadState(): SyncState =
        runCatching { if (stateFile.baseFile.exists()) SyncState.fromJson(String(stateFile.readFully())) else SyncState() }
            .getOrElse {
                AppLog.error("state", it)
                SyncState()
            }

    private fun saveState(state: SyncState) = writeSafely(stateFile.baseFile, state.toJson().toByteArray())

    // ── sync ──────────────────────────────────────────────────────────────

    private fun mirror(started: Int) = object : Mirror {
        override fun write(path: String, data: ByteArray) {
            val file = local(path)
            // What is replaced is kept.
            if (file.isFile && !file.readBytes().contentEquals(data)) versions.keep(path, file.readBytes())
            store(started, file, data)
        }

        override fun delete(path: String) {
            synchronized(writing) {
                if (started != generation) return
                val file = local(path)
                if (file.isFile) {
                    versions.keep(path, file.readBytes())
                    file.delete()
                }
                // Folders left empty go too.
                var dir = file.parentFile
                while (dir != null && dir != mirrorDir && dir.delete()) dir = dir.parentFile
            }
        }

        override fun exists(path: String) = local(path).isFile
        override fun read(path: String) = local(path).takeIf { it.isFile }?.readBytes()
    }

    private fun local(path: String): File {
        // Names are checked before they get here: this is a second look.
        if (path.split('/').any { part -> !Paths.isSafeName(part) }) throw IOException("refused path")
        return File(mirrorDir, path)
    }

    /** Whole or not at all. */
    private fun store(started: Int, file: File, data: ByteArray) {
        synchronized(writing) {
            if (started != generation) throw Cancelled()
            var parent = file.parentFile
            while (parent != null && parent != context.filesDir) {
                if (parent.isFile) parent.delete() // was a file on the server, is a folder now
                parent = parent.parentFile
            }
            file.parentFile!!.mkdirs()
            if (file.isDirectory) file.deleteRecursively()
            writeSafely(file, data)
        }
    }

    /** The notes folder [root] on the server, its locked folders in plain text for the phone. */
    fun notes(cloud: Cloud, root: String = Prefs.folder(context)): LockedNotes = LockedNotes(
        CloudNotes(cloud, root), root, context.app.locks ?: throw IOException("signed out"),
        { root == Prefs.folder(context) && Prefs.writable(context) }, { AppLog.error("lock", it) },
    )

    private fun wifi(): Boolean = context.getSystemService(ConnectivityManager::class.java)?.let { !it.isActiveNetworkMetered } == true

    /**
     * Brings the copy up to date, then sends what was changed on the phone when the folder may be written;
     * [full] lists every folder again; [remove] goes on after a sync stopped by many removals. [done] is called
     * on the main thread with what to tell the user, or null.
     */
    fun sync(full: Boolean = false, remove: Boolean = false, done: (String?) -> Unit = {}) {
        val start = generation
        io.execute {
            if (start != generation) {
                main.post { done(null) }
                return@execute
            }
            val cloud = context.app.pond.cloud
            if (cloud == null) {
                main.post { done(null) }
                return@execute
            }
            syncing = true
            changed()
            var held = 0
            val message = try {
                cloud.checkAccount()
                val keep = Prefs.keep(context)
                val wanted = keep == Keep.ALL || (keep == Keep.WIFI && wifi())
                val state = loadState()
                val root = Prefs.folder(context)
                val locks = try {
                    context.app.locks!!
                } catch (e: Exception) {
                    AppLog.error("lock", e)
                    throw LocksUnreadable()
                }
                val notes = notes(cloud, root)
                val pending = journal
                val writable = Prefs.writable(context)
                val first = state.items.isEmpty()
                var lockSaid: String? = null
                if (writable) for (folder in locks.unlocking(root)) {
                    // Before the folder is listed: what is readable in a locked folder would be encrypted again.
                    if (!notes.unlock(folder)) {
                        locks.lock("$root/$folder")
                        lockSaid = context.getString(R.string.unlock_too_large, folder)
                    }
                }
                val already = notes.leftReadable
                val result = Sync(
                    notes, mirror(start), state, { wanted },
                    {
                        commit(start, it)
                        // Saved only once everything is listed: a file that fails to come afterwards changes nothing to that.
                        if (start == generation) complete = true
                    },
                    { start != generation },
                    stop = { listed ->
                        // Another phone locked them: they are not deleted.
                        val away = locks.foreign(root)
                        val gone = listed.filter { it.substringBefore('/') !in away }
                        val all = state.items.values.count { !it.isFolder && Paths.isNote(it.path) }
                        val deleted = if (writable) pending?.gone()?.keys?.count { Paths.isNote(it) } ?: 0 else 0
                        val going = gone.size + deleted
                        if (!remove && Removals.ask(going, all, Setting.REMOVE_PERCENT.get(context))) going else 0
                    },
                    progress = ::step,
                    failure = { AppLog.error("read", it) },
                    parallel = Setting.PARALLEL.get(context),
                ).run(full || locks.unsettled(root))
                if (notes.leftReadable > already) lockSaid = context.getString(R.string.lock_left, notes.leftReadable - already)
                held = result.stopped
                if (start == generation && (held > 0 || result.emptyRemote)) complete = false
                if (start == generation && held == 0) syncedAt = System.currentTimeMillis()
                if (start == generation && held == 0 && !result.emptyRemote && (full || first)) {
                    prefs(context).edit().putLong(FULL_AT, System.currentTimeMillis()).apply()
                }
                var said = tell(result)
                if (held == 0) {
                    pins(cloud, locks)
                    if (writable && !result.emptyRemote && pending != null && !pending.isEmpty && start == generation) {
                        said = send(start, notes, pending, state) ?: said
                    }
                    runCatching { tellComputers(cloud, locks, root) }.onFailure { AppLog.error("computers", it) }
                }
                said ?: lockSaid
            } catch (e: Cancelled) {
                null
            } catch (e: Exception) {
                AppLog.error("sync", e)
                context.getString(
                    when (e) {
                        is Cloud.Denied -> R.string.sync_denied
                        is LocksUnreadable -> R.string.locks_unreadable
                        is IOException -> R.string.sync_offline
                        else -> R.string.sync_failed
                    },
                )
            }
            if (start == generation) {
                stopped = held
                problem = message
                refreshItems()
                // Also what an interrupted sync brought.
                runCatching { reindex(start) }.onFailure { AppLog.error("index", it) }
            }
            syncing = false
            progress = null
            changed()
            main.post { done(message) }
        }
    }

    private fun send(start: Int, notes: LockedNotes, pending: Journal, state: SyncState): String? {
        val push = Push(
            notes, pending, state, mirror(start), versions,
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()), { start != generation || !Prefs.writable(context) },
            progress = ::step,
            failure = { AppLog.error("send", it) },
        )
        try {
            return tell(push.run())
        } finally {
            commit(start, state)
        }
    }

    private fun tell(result: PushResult): String? {
        AppLog.write("send", "sent ${result.sent}, conflicts ${result.conflicts.size}, kept ${result.kept.size}, restored ${result.restored.size}, failed ${result.failed}")
        return when {
            result.conflicts.isNotEmpty() -> context.getString(R.string.sync_conflicts, result.conflicts.size)
            result.kept.isNotEmpty() -> context.getString(R.string.sync_kept, result.kept.size)
            result.restored.isNotEmpty() -> context.getString(R.string.sync_restored, result.restored.size)
            result.failed > 0 -> context.getString(R.string.sync_not_sent, result.failed)
            else -> null
        }
    }

    private fun pins(cloud: Cloud, locks: LockBook) {
        try {
            syncPins(cloud, locks, { context.marks.allPins }, { context.marks.allPins = it })
        } catch (e: Exception) {
            AppLog.error("pins", e)
        }
    }

    private fun tell(result: SyncResult): String? {
        AppLog.write("sync", "written ${result.written.size}, removed ${result.removed.size}, failed ${result.failed}, too large ${result.tooLarge}")
        return when {
            result.stopped > 0 -> context.getString(R.string.sync_stopped, result.stopped)
            result.emptyRemote -> context.getString(R.string.sync_empty_remote, Prefs.folder(context))
            result.failed > 0 -> context.getString(R.string.sync_some_failed, result.failed)
            result.tooLarge > 0 -> context.getString(R.string.sync_too_large, result.tooLarge)
            else -> null
        }
    }

    /** The listing is saved, then shown with the notes read so far. */
    private fun commit(start: Int, state: SyncState) {
        synchronized(writing) {
            if (start != generation) return
            saveState(state)
            server = state.items.toMap()
            refreshItems()
        }
        reindex(start)
        changed()
    }

    @Synchronized private fun reindex(start: Int) {
        val listed = items
        val known = index.tags()
        index.remove(known.keys.filter { listed[it]?.isFolder != false })
        val lines = Setting.EXCERPT_LINES.get(context)
        val max = Setting.INDEX_MAX_KB.get(context) * 1024
        for (item in listed.values) {
            if (start != generation) return
            val have = item.have ?: continue
            if (item.isFolder || !Paths.isNote(item.path) || known[item.path] == have) continue
            runCatching {
                val note = Note.parse(String(data(item.path) ?: return@runCatching))
                index.put(item.path, note, note.created ?: item.created, item.modified, have, lines, max)
            }.onFailure { AppLog.error("index", it) }
        }
        val kept = listed.values.filter { !it.isFolder }.map { openedName(it) }.toSet()
        openedDir.listFiles()?.filter { it.name !in kept }?.forEach { it.delete() }
    }

    /** Reads the notes again into the index, after a setting that changes it. */
    fun rebuild() {
        val start = generation
        io.execute {
            index.clear()
            runCatching { reindex(start) }.onFailure { AppLog.error("index", it) }
            changed()
        }
    }

    // ── reading ───────────────────────────────────────────────────────────

    /** Whether the server's folder holds this file. */
    fun isFile(path: String) = items[path]?.isFolder == false

    fun files(): List<String> = items.values.filter { !it.isFolder }.map { it.path }

    /**
     * The folders shown in [folder], with how many notes each holds at any depth. A folder of attachments only
     * ("resources") is not shown.
     */
    fun folders(folder: String): List<Pair<String, Int>> {
        val all = items.values
        return all.filter { it.isFolder && Paths.parent(it.path) == folder }.mapNotNull { f ->
            val below = all.filter { !it.isFolder && it.path.startsWith(f.path + "/") }
            val notes = below.count { Paths.isNote(it.path) }
            if (notes == 0 && below.isNotEmpty()) null else f.path to notes
        }
    }

    /** The content of a file: what was changed on the phone, else the copy of the server's. */
    private fun data(path: String): ByteArray? {
        val pending = journal
        return pending?.content(path) ?: local(pending?.origin(path) ?: path).takeIf { it.isFile }?.readBytes()
    }

    /** The text of a note; null when the phone does not have it. */
    fun text(path: String): String? = if (!isFile(path)) null else runCatching { data(path)?.let { String(it) } }.getOrNull()

    private fun openedName(item: Item): String =
        MessageDigest.getInstance("SHA-256").digest("${item.path}\n${item.tag}".toByteArray()).joinToString("") { "%02x".format(it) }

    /** The copy of a picture or attachment already on the phone, current or not; asks nothing from the network. */
    fun stored(path: String): File? {
        val item = items[path]?.takeIf { !it.isFolder } ?: return null
        journal?.contentFileOf(path)?.let { return it }
        val copy = local(journal?.origin(path) ?: path)
        if (item.have == item.tag && copy.isFile) return copy
        val opened = File(openedDir, openedName(item))
        return opened.takeIf { it.isFile } ?: copy.takeIf { it.isFile }
    }

    /**
     * The file for the note being read: fetched now if the phone does not have this version. Not for the main
     * thread. Without a network, an older copy if there is one.
     */
    fun fetch(path: String): File? {
        val start = generation
        val item = items[path]?.takeIf { !it.isFolder } ?: return null
        journal?.contentFileOf(path)?.let { return it }
        val origin = journal?.origin(path) ?: path
        val copy = local(origin)
        if (item.have == item.tag && copy.isFile) return copy
        val opened = File(openedDir, openedName(item))
        if (opened.isFile) return opened
        return try {
            val cloud = context.app.pond.cloud ?: return stored(path)
            store(start, opened, notes(cloud).get(origin))
            opened
        } catch (e: Exception) {
            AppLog.error("fetch", e)
            stored(path)
        }
    }

    /**
     * The content of a file as it is now, fetched if need be; null when an up to date copy cannot be had. Not for
     * the main thread.
     */
    fun current(path: String): ByteArray? {
        journal?.content(path)?.let { return it }
        val start = generation
        val item = items[path]?.takeIf { !it.isFolder } ?: return null
        val origin = journal?.origin(path) ?: path
        val copy = local(origin)
        if (item.have == item.tag && copy.isFile) return copy.readBytes()
        val opened = File(openedDir, openedName(item))
        if (opened.isFile) return opened.readBytes()
        return try {
            val cloud = context.app.pond.cloud ?: return null
            notes(cloud).get(origin).also { store(start, opened, it) }
        } catch (e: Exception) {
            AppLog.error("fetch", e)
            null
        }
    }

    /** [path] now holds [data], as another member of a group made it. */
    fun receive(path: String, data: ByteArray) {
        val pending = changes()
        pending.undelete(path)
        refreshItems()
        if (isFile(path)) {
            val now = current(path) ?: throw IOException("the file is not on the phone yet")
            save(path, data, Opened(now, tagOf(path)))
        } else {
            pending.create(path, data)
            changedHere()
        }
    }

    // ── changing ──────────────────────────────────────────────────────────

    val writable: Boolean get() = Prefs.writable(context) && journal != null

    /** Whether [path] has something that is not on the server yet. */
    fun unsent(path: String): Boolean = journal?.unsent(path) == true

    private fun changes(): Journal {
        check(Prefs.writable(context)) { "the notes folder is read-only" }
        return journal ?: error("signed out")
    }

    /** Shows a change at once, then puts it in the search index. */
    private fun changedHere() {
        refreshItems()
        changed()
        val start = generation
        indexer.execute {
            runCatching { reindex(start) }.onFailure { AppLog.error("index", it) }
            changed()
        }
    }

    /** The server version of [path] the phone holds; "" when there is something not sent. */
    private fun tagOf(path: String): String {
        val pending = journal
        if (pending != null && pending.content(path) != null) return ""
        val item = server[pending?.origin(path) ?: path]
        return item?.have ?: ""
    }

    /** To change a file: keep what this returns, and give it to [save]. Null when the phone does not have it. */
    fun open(path: String): Opened? {
        val tag = tagOf(path)
        return if (!isFile(path)) null else data(path)?.let { Opened(it, tag) }
    }

    /**
     * [path] now holds [data], changed from [from]. Returns what the next change of the same editing starts
     * from.
     */
    fun save(path: String, data: ByteArray, from: Opened): Opened {
        val pending = changes()
        if (from.data.contentEquals(data)) return from
        if (!pending.unsent(path)) versions.keep(path, from.data)
        pending.edit(path, data, from.data, from.tag)
        changedHere()
        return Opened(data, "")
    }

    /** A free path for [name] in [folder], or null when the name cannot be used. [but]: the file being renamed. */
    private fun free(folder: String, name: String, but: String? = null): String? {
        val clean = Names.clean(name)?.takeIf { !Paths.isHidden(it) } ?: return null
        val pending = journal
        // Names that differ by case only are one file on a computer.
        val others = items.keys + pending?.gone()?.keys.orEmpty() + pending?.moves()?.values.orEmpty()
        // Its own name, and the one it still has on the server, are free for it.
        val own = but?.let { setOf(it, pending?.origin(it)) }.orEmpty()
        val taken = others.filter { it !in own }.map { it.lowercase() }.toSet()
        return Names.free(Paths.join(folder, clean)) { it.lowercase() in taken }
            .takeIf { folder.isEmpty() || !isLocked(folder) || Paths.name(it).toByteArray().size <= FolderKey.MAX_NAME }
    }

    // ── locked folders ────────────────────────────────────────────────────

    private fun lockName(path: String) = "${Prefs.folder(context)}/${path.substringBefore('/')}"
    private fun locks(): LockBook? = runCatching { context.app.locks }.getOrNull()

    /** Whether [path] is a locked folder or in one. */
    fun isLocked(path: String): Boolean = path.isNotEmpty() && locks()?.key(lockName(path)) != null

    /** Whether it is locked with a key this phone does not have. */
    fun isAway(path: String): Boolean = path.isNotEmpty() && locks()?.isForeign(lockName(path)) == true

    /** The folder [name], at the top of the notes folder, is encrypted from now on: at the next sync on the server. */
    fun lock(name: String) {
        changes()
        context.app.locks!!.lock(lockName(name))
        changed()
    }

    fun unlock(name: String) {
        changes()
        context.app.locks!!.unlock(lockName(name))
        changed()
    }

    /** Tells the paired computers now; [done] gets whether it worked. Else the next sync does it. */
    fun tellComputers(done: (Boolean) -> Unit) {
        teller.execute {
            val told = runCatching {
                tellComputers(context.app.pond.cloud ?: throw IOException("signed out"), context.app.locks!!, Prefs.folder(context))
            }.onFailure { AppLog.error("computers", it) }
            main.post { done(told.isSuccess) }
        }
    }

    /** Takes the recovery key [master] when it opens a folder locked elsewhere; [done] gets whether it does. */
    fun recover(master: ByteArray, done: (Result<Boolean>) -> Unit) = online({ cloud ->
        val locks = context.app.locks!!
        val root = Prefs.folder(context)
        val markers = locks.foreign(root).mapNotNull { folder -> runCatching { Marker.parse(cloud.get("$root/$folder/${Marker.NAME}", 65536)) }.onFailure { AppLog.error("lock", it) }.getOrNull() }
        locks.recover(master, markers)
    }, done)

    private fun noteName(name: String) = if (name.trim().endsWith(".md", ignoreCase = true)) name.trim() else "${name.trim()}.md"

    /** The new note's path, or null when the name cannot be used. */
    fun create(folder: String, name: String, text: String = ""): String? {
        if (Names.clean(name) == null) return null
        val pending = changes()
        val path = free(folder, noteName(name)) ?: return null
        pending.create(path, text.toByteArray())
        changedHere()
        return path
    }

    fun createFolder(folder: String, name: String): String? {
        val pending = changes()
        val path = free(folder, name) ?: return null
        pending.addFolder(path)
        changedHere()
        return path
    }

    /** To the trash. */
    fun delete(path: String) {
        val pending = changes()
        data(path)?.let { versions.keep(path, it) }
        val origin = server[pending.origin(path)]
        pending.delete(path, origin?.have ?: origin?.tag)
        context.marks.pin(path, false)
        changedHere()
    }

    /** With all it holds, to the trash. */
    fun deleteFolder(path: String) {
        val pending = changes()
        val under = files().filter { Paths.within(it, path) }
        // The versions the server has are kept when they are deleted there.
        under.filter { pending.unsent(it) }.forEach { file -> data(file)?.let { versions.keep(file, it) } }
        pending.deleteFolder(path, under.associateWith { file -> server[pending.origin(file)]?.let { it.have ?: it.tag } })
        context.marks.pins.filter { Paths.within(it, path) }.forEach { context.marks.pin(it, false) }
        changedHere()
    }

    /**
     * Renames or moves a folder with all it holds. [before] is told the new path just before anything changes.
     * The links of its notes that lead out of it are written again. Returns the new path, or null when the name
     * cannot be used.
     */
    fun moveFolder(path: String, folder: String, name: String, before: (String) -> Unit = {}): String? {
        val pending = changes()
        val clean = Names.clean(name) ?: return null
        if (Paths.within(folder, path)) return null
        if (Paths.join(folder, clean) == path) return path
        val top = Paths.parent(path).isEmpty()
        if (isAway(path) || isAway(folder) || top && folder.isNotEmpty() && isLocked(path)) return null
        val target = free(folder, clean, but = path) ?: return null
        if (top && isLocked(path)) {
            val locks = context.app.locks!!
            locks.copy(lockName(path), lockName(target))
            if (server[path] == null) locks.drop(lockName(path))
        }
        val all = files().toSet()
        fun moved(file: String) = if (Paths.within(file, path)) Paths.rehome(file, path, target) else file
        val under = all.filter { Paths.within(it, path) }
        before(target)
        for (note in under.filter { Paths.isNote(it) }) {
            val opened = open(note) ?: continue
            val text = Editable.decode(opened.data) ?: continue
            val new = Links.rebase(text, Paths.parent(note), Paths.parent(moved(note)), all, ::moved)
            if (new != text) save(note, new.toByteArray(), opened)
        }
        val marks = context.marks
        marks.pins.filter { Paths.within(it, path) }.forEach { marks.movePin(it, moved(it)) }
        items.values.filter { it.isFolder && Paths.within(it.path, path) }.forEach { marks.sort(moved(it.path), marks.sort(it.path)) }
        pending.moveFolder(path, target, under)
        under.forEach { versions.rename(it, moved(it)) }
        changedHere()
        return target
    }

    /** The copies kept because of a conflict, to be compared and deleted. */
    fun conflicts(): List<String> = files().filter { Paths.isNote(it) && Names.isConflict(it) }.sorted()

    /**
     * Ends a conflict with the text of [copy]: the note [path] takes it, and the copy goes to the trash. What the
     * note held is among its previous versions. False, and nothing changed, when the phone does not have both.
     */
    fun keepCopy(copy: String, path: String): Boolean {
        val chosen = open(copy) ?: return false
        val note = open(path) ?: return false
        versions.keep(path, note.data)
        save(path, chosen.data, note)
        delete(copy)
        return true
    }

    /**
     * Renames or moves a note. [adjust]: the links of the note to files are written again for its new folder.
     * Returns the new path, or null when the name cannot be used.
     */
    fun move(path: String, folder: String, name: String, adjust: Boolean = true): String? {
        val pending = changes()
        if (Names.clean(name) == null) return null
        val wanted = noteName(name)
        if (Paths.join(folder, Names.clean(wanted)!!) == path) return path
        val target = free(folder, wanted, but = path) ?: return null
        val from = Paths.parent(path)
        if (adjust && from != folder) {
            val before = open(path)
            val text = before?.let { Editable.decode(it.data) }
            if (text != null) save(path, Links.rebase(text, from, folder, files().toSet()).toByteArray(), before)
        }
        context.marks.movePin(path, target)
        pending.move(path, target)
        versions.rename(path, target)
        changedHere()
        return target
    }

    /**
     * Copies a picture for a note of [noteFolder]: to the nearest "resources" folder, else one next to the
     * note. Returns the link to write in the note; null when it is too large or cannot be named.
     */
    fun addImage(noteFolder: String, name: String, data: ByteArray): String? {
        val pending = changes()
        if (data.size > Setting.MAX_FILE_MB.get(context) * 1024L * 1024) return null
        val folders = items.values.filter { it.isFolder }.map { it.path }.toSet()
        val path = free(Links.resources(noteFolder, folders), name) ?: return null
        pending.create(path, data)
        changedHere()
        return Links.relative(noteFolder, path)
    }

    /** Sets the checkbox of [line] of the note as it was [shown]; null when it cannot be done. */
    fun tick(path: String, shown: Opened, line: Int, checked: Boolean): Opened? {
        if (!writable) return null
        val text = Editable.decode(shown.data) ?: return null
        val new = Tasks.set(text, line, checked) ?: return null
        return save(path, new.toByteArray(), shown)
    }

    // ── the server's trash ────────────────────────────────────────────────

    /** Runs on the sync thread; [done] on the main thread. */
    private fun <T> online(work: (Cloud) -> T, done: (Result<T>) -> Unit) {
        io.execute {
            val result = runCatching { work(context.app.pond.cloud ?: throw IOException("signed out")) }
            result.onFailure { AppLog.error("trash", it) }
            main.post { done(result) }
        }
    }

    fun trash(done: (Result<List<Trashed>>) -> Unit) = online({ cloud ->
        val locks = context.app.locks!!
        trashed(cloud).filter { Paths.name(it.original) != Marker.NAME }.map { Trashed(it.path, locks.show(it.original), it.deleted) }
    }, done)

    /** Whether a file of the trash can go back: it came from the notes folder, which may be written. */
    fun restorable(file: Trashed): Boolean = writable && file.original.startsWith(Prefs.folder(context) + "/")

    fun restore(file: Trashed, done: (Result<String>) -> Unit) = online({ cloud ->
        check(restorable(file)) { "the notes folder is read-only" }
        val notes = notes(cloud)
        val locks = context.app.locks!!
        val wanted = file.original.removePrefix(Prefs.folder(context) + "/")
        val key = locks.keys().firstOrNull { it.openName(Paths.name(file.path)) != null }
        // From a locked folder that is gone: it comes back locked.
        if (key != null && '/' in wanted && !isLocked(wanted) && items[wanted.substringBefore('/')] == null) locks.adopt(lockName(wanted), key)
        var folder = ""
        for (part in Paths.parent(wanted).split('/').filter { it.isNotEmpty() }) {
            folder = Paths.join(folder, part)
            notes.mkdir(folder)
        }
        val there = notes.list(Paths.parent(wanted)).map { it.name.lowercase() }.toSet()
        val target = Names.free(wanted) { Paths.name(it).lowercase() in there }
        val now = if ('/' in target) locks.key(lockName(target)) else null
        if (now?.id == key?.id) {
            cloud.move(file.path, "${Prefs.folder(context)}/${notes.real(target)}")
        } else {
            // Locked or unlocked since: written again as it is to be now. The one in the trash stays there.
            val data = cloud.get(file.path)
            notes.put(target, key?.open(data) ?: data, null)
        }
        target
    }) { result ->
        if (result.isSuccess) sync(full = true)
        done(result)
    }

    // ── clearing ──────────────────────────────────────────────────────────

    private val owner get() = ownerFor(Prefs.folder(context))

    /** After a sign-in: a copy made for another account or folder is not shown to this one. */
    fun accountChanged() {
        // Signed out when beta8 came, with changes of the former default not sent: they go first.
        val left = ownerFor(Prefs.OLD_DEFAULT)?.let { File(context.filesDir, "pending/${key(it)}") }
        if (Prefs.neverChosen(context) && left != null && File(left, "journal.json").exists() && !Journal(left).isEmpty) {
            Prefs.stayForNow(context)
        }
        val previous = prefs(context).getString("owner", null)
        val now = owner ?: return
        if (previous != now) {
            if (previous != null || items.isNotEmpty()) wipe()
            prefs(context).edit().putString("owner", now).apply()
            changedHere()
        }
    }

    /** Removes the whole copy, and what the phone remembered about these notes. */
    fun wipe() {
        asideDir.deleteRecursively()
        clear()
    }

    private fun clear() {
        synchronized(writing) {
            generation++
            server = emptyMap()
            items = emptyMap()
            stopped = 0
            complete = false
            syncedAt = 0
            problem = null
            stateFile.delete()
            mirrorDir.deleteRecursively()
            openedDir.deleteRecursively()
            // Copies of notes too. What was not sent is kept: it exists nowhere else.
            versionsDir.deleteRecursively()
            File(context.cacheDir, "open").deleteRecursively()
        }
        context.marks.clear()
        prefs(context).edit().remove("owner").remove(FULL_AT).apply()
        // At once, so that no screen shows them; and after a sync still running, which may be writing them.
        index.clear()
        io.execute {
            index.clear()
            changed()
        }
        changed()
    }

    /**
     * Another notes folder: the copy of the former one goes. Nothing changes on the server; what was not sent
     * and the previous versions stay on the phone, for when that folder is used again.
     */
    fun changeFolder(folder: String) {
        if (folder == Prefs.folder(context)) return Prefs.stay(context)
        val from = owner?.let { File(asideDir, key(it)) }
        if (from != null && versionsDir.exists()) {
            asideDir.mkdirs()
            from.deleteRecursively()
            versionsDir.renameTo(from)
        }
        clear()
        Prefs.setFolder(context, folder)
        locks()?.retell()
        accountChanged()
        owner?.let { File(asideDir, key(it)) }?.takeIf { it.exists() }?.renameTo(versionsDir)
    }

    /** From the former default to "Notes", when nothing is left to send there. True when the folder changed. */
    fun moveToDefault(): Boolean {
        if (!Prefs.moving(context) || journal?.isEmpty == false) return false
        AppLog.write("folder", "to the default folder")
        changeFolder(Prefs.DEFAULT_FOLDER)
        with(Prefs) { context.movedNotice = true }
        return true
    }

    private companion object {
        const val FULL_AT = "fullListAt"
    }

    /** For tests: waits for what was asked before. */
    internal fun idle() {
        teller.submit {}.get()
        io.submit {}.get()
        indexer.submit {}.get()
    }
}
