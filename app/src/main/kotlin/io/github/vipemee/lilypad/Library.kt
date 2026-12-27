package io.github.vipemee.lilypad

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import io.github.vipemee.lilypad.core.Cancelled
import io.github.vipemee.lilypad.core.Item
import io.github.vipemee.lilypad.core.Mirror
import io.github.vipemee.lilypad.core.Note
import io.github.vipemee.lilypad.core.NotesSource
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Remote
import io.github.vipemee.lilypad.core.Sync
import io.github.vipemee.lilypad.core.SyncResult
import io.github.vipemee.lilypad.core.SyncState
import io.github.vipemee.pond.Cloud
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * The copy of the notes folder in the app's private storage, and what keeps it up to date. The screens only
 * read this copy. Syncs and clearing run one at a time on one thread.
 */
class Library(private val context: Context) {
    private val mirrorDir = File(context.filesDir, "notes")
    /** Pictures and attachments fetched when a note was opened, named after their version. */
    private val openedDir = File(context.filesDir, "opened")
    private val stateFile = AtomicFile(File(context.filesDir, "sync.json"))
    val index = Index(context)

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Grows with each clearing: what started before must write nothing more. */
    @Volatile private var generation = 0
    private val writing = Any()

    /** The listing as last saved. */
    @Volatile var items: Map<String, Item> = loadState().items.toMap()
        private set

    @Volatile var syncing = false
        private set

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

    private fun changed() {
        main.post { listeners.toList().forEach { it() } }
    }

    private fun loadState(): SyncState =
        runCatching { if (stateFile.baseFile.exists()) SyncState.fromJson(String(stateFile.readFully())) else SyncState() }
            .getOrElse {
                AppLog.error("state", it)
                SyncState()
            }

    private fun saveState(state: SyncState) {
        val out = stateFile.startWrite()
        try {
            out.write(state.toJson().toByteArray())
            stateFile.finishWrite(out)
        } catch (e: Exception) {
            stateFile.failWrite(out)
            throw e
        }
    }

    // ── sync ──────────────────────────────────────────────────────────────

    private fun source(cloud: Cloud, root: String) = object : NotesSource {
        private fun full(path: String) = if (path.isEmpty()) root else "$root/$path"
        override fun list(folder: String) = cloud.list(full(folder)).map { Remote(it.name, it.tag, it.isFolder, it.modified) }
        override fun get(path: String) = cloud.get(full(path))
    }

    private fun mirror(started: Int) = object : Mirror {
        override fun write(path: String, data: ByteArray) = store(started, local(path), data)

        override fun delete(path: String) {
            synchronized(writing) {
                if (started != generation) return
                val file = local(path)
                if (file.isFile) file.delete()
                // Folders left empty go too.
                var dir = file.parentFile
                while (dir != null && dir != mirrorDir && dir.delete()) dir = dir.parentFile
            }
        }

        override fun exists(path: String) = local(path).isFile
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
            val temp = File(context.filesDir, "incoming.tmp")
            temp.writeBytes(data)
            if (!temp.renameTo(file)) throw IOException("could not store a file")
        }
    }

    private fun wifi(): Boolean = context.getSystemService(ConnectivityManager::class.java)?.let { !it.isActiveNetworkMetered } == true

    /**
     * Brings the copy up to date; [full] lists every folder again. [done] is called on the main thread with
     * what to tell the user, or null.
     */
    fun sync(full: Boolean = false, done: (String?) -> Unit = {}) {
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
            val message = try {
                cloud.checkAccount()
                val keep = Prefs.keep(context)
                val wanted = keep == Keep.ALL || (keep == Keep.WIFI && wifi())
                val state = loadState()
                val result = Sync(
                    source(cloud, Prefs.folder(context)), mirror(start), state, { wanted },
                    { commit(start, it) }, { start != generation },
                ).run(full)
                if (start == generation) syncedAt = System.currentTimeMillis()
                tell(result)
            } catch (e: Cancelled) {
                null
            } catch (e: Exception) {
                AppLog.error("sync", e)
                context.getString(
                    when (e) {
                        is Cloud.Denied -> R.string.sync_denied
                        is IOException -> R.string.sync_offline
                        else -> R.string.sync_failed
                    },
                )
            }
            if (start == generation) {
                problem = message
                // Also what an interrupted sync brought.
                runCatching { reindex(start) }.onFailure { AppLog.error("index", it) }
            }
            syncing = false
            changed()
            main.post { done(message) }
        }
    }

    private fun tell(result: SyncResult): String? {
        AppLog.write("sync", "written ${result.written.size}, removed ${result.removed.size}, failed ${result.failed}, too large ${result.tooLarge}")
        return when {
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
            items = state.items.toMap()
        }
        reindex(start)
        changed()
    }

    private fun reindex(start: Int) {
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
                val note = Note.parse(local(item.path).readText())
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

    /** The text of a note, from the copy; null when the phone does not have it. */
    fun text(path: String): String? = if (!isFile(path)) null else runCatching { local(path).readText() }.getOrNull()

    private fun openedName(item: Item): String =
        MessageDigest.getInstance("SHA-256").digest("${item.path}\n${item.tag}".toByteArray()).joinToString("") { "%02x".format(it) }

    /** The copy of a picture or attachment already on the phone, current or not; asks nothing from the network. */
    fun stored(path: String): File? {
        val item = items[path]?.takeIf { !it.isFolder } ?: return null
        val copy = local(path)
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
        val copy = local(path)
        if (item.have == item.tag && copy.isFile) return copy
        val opened = File(openedDir, openedName(item))
        if (opened.isFile) return opened
        return try {
            val cloud = context.app.pond.cloud ?: return stored(path)
            store(start, opened, source(cloud, Prefs.folder(context)).get(path))
            opened
        } catch (e: Exception) {
            AppLog.error("fetch", e)
            stored(path)
        }
    }

    // ── clearing ──────────────────────────────────────────────────────────

    private val owner get() = context.app.pond.account?.let { "${it.server}\n${it.login}\n${Prefs.folder(context)}" }

    /** After a sign-in: a copy made for another account or folder is not shown to this one. */
    fun accountChanged() {
        val previous = prefs(context).getString("owner", null)
        val now = owner ?: return
        if (previous != now) {
            if (previous != null || items.isNotEmpty()) wipe()
            prefs(context).edit().putString("owner", now).apply()
        }
    }

    /** Removes the whole copy, and what the phone remembered about these notes. */
    fun wipe() {
        synchronized(writing) {
            generation++
            items = emptyMap()
            syncedAt = 0
            problem = null
            stateFile.delete()
            mirrorDir.deleteRecursively()
            openedDir.deleteRecursively()
            File(context.cacheDir, "open").deleteRecursively()
        }
        context.marks.clear()
        prefs(context).edit().remove("owner").apply()
        // At once, so that no screen shows them; and after a sync still running, which may be writing them.
        index.clear()
        io.execute {
            index.clear()
            changed()
        }
        changed()
    }

    /** Another notes folder: the copy of the former one goes. */
    fun changeFolder(folder: String) {
        if (folder == Prefs.folder(context)) return
        wipe()
        Prefs.setFolder(context, folder)
        accountChanged()
    }

    /** For tests: waits for what was asked before. */
    internal fun idle() {
        io.submit {}.get()
    }
}
