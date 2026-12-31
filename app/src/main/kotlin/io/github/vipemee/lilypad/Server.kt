package io.github.vipemee.lilypad

import java.io.IOException
import io.github.vipemee.lilypad.core.Changed
import io.github.vipemee.lilypad.core.LockBook
import io.github.vipemee.lilypad.core.NotesServer
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Pins
import io.github.vipemee.lilypad.core.Remote
import io.github.vipemee.pond.Cloud
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A file in the app's trash on the server. [original] is where it was, as a path of the account. */
class Trashed(val path: String, val original: String, val deleted: Long)

private const val TRASH = "${Prefs.ROOT}/${Guard.TRASH}"
private const val BRIDGES = "${Prefs.ROOT}/bridges"
private const val STATE = "${Prefs.ROOT}/state.json"

private const val MOST_LATER = 20

private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

/** The notes folder [root] of the account. */
class CloudNotes(private val cloud: Cloud, private val root: String) : NotesServer {
    private fun full(path: String) = if (path.isEmpty()) root else "$root/$path"

    override fun list(folder: String) = cloud.list(full(folder)).map { Remote(it.name, it.tag, it.isFolder, it.modified) }
    override fun get(path: String) = cloud.get(full(path))

    override fun put(path: String, data: ByteArray, tag: String?): String? = try {
        try {
            cloud.putIf(full(path), data, tag)
        } catch (e: Cloud.NotFound) {
            // The first file of a notes folder that is not there yet.
            if (tag != null || '/' in path) throw e
            cloud.mkdir(root)
            cloud.putIf(full(path), data, null)
        }
    } catch (e: Cloud.Changed) {
        throw Changed()
    }

    override fun move(from: String, to: String) = try {
        cloud.move(full(from), full(to))
    } catch (e: Cloud.Changed) {
        throw Changed()
    }

    override fun mkdir(folder: String) {
        try {
            cloud.mkdir(full(folder))
        } catch (e: IOException) {
            // The notes folder itself is not there yet, as for a member who never had notes.
            if (e.message?.endsWith("HTTP 409") != true) throw e
            cloud.mkdir(root)
            cloud.mkdir(full(folder))
        }
    }

    /** To `LilyPad/trash/<time>/<where it was>`. */
    override fun trash(path: String) {
        cloud.checkOwn(Prefs.ROOT)
        val now = System.currentTimeMillis()
        // Deleted twice within a second: the next second, as the name tells where it goes back.
        for (later in 0..MOST_LATER) {
            val target = "$TRASH/${stamp().format(Date(now + later * 1000L))}/${full(path)}"
            var folder = ""
            for (part in Paths.parent(target).split('/')) {
                folder = Paths.join(folder, part)
                cloud.mkdir(folder)
            }
            try {
                return cloud.move(full(path), target)
            } catch (e: Cloud.Changed) {
                if (later == MOST_LATER) throw Changed()
            }
        }
    }
}

/** Newest first. */
fun trashed(cloud: Cloud): List<Trashed> {
    val out = ArrayList<Trashed>()
    fun walk(stamp: String, folder: String, deleted: Long, depth: Int) {
        for (e in cloud.list("$TRASH/$stamp${if (folder.isEmpty()) "" else "/$folder"}")) {
            val path = Paths.join(folder, e.name)
            if (e.isFolder) {
                if (depth < 32) walk(stamp, path, deleted, depth + 1)
            } else {
                out.add(Trashed("$TRASH/$stamp/$path", path, deleted))
            }
        }
    }
    for (e in cloud.list(TRASH)) {
        val time = runCatching { stamp().parse(e.name)!!.time }.getOrNull() ?: continue
        if (e.isFolder) walk(e.name, "", time, 0)
    }
    return out.sortedByDescending { it.deleted }
}

/**
 * Brings the pins of the phone and of `LilyPad/state.json` together. [local] is read and [save]d around the
 * network calls; a file changed meanwhile is for the next sync.
 */
fun syncPins(cloud: Cloud, locks: LockBook, local: () -> Pins, save: (Pins) -> Unit) {
    val entry = cloud.list(Prefs.ROOT).firstOrNull { it.name == "state.json" && !it.isFolder }
    val server = Pins(entry?.let { String(cloud.get(STATE, 1_000_000)) })
    val merged = local().apply { merge(server.renamed { _, path -> locks.show(path) }) }
    save(local().apply { merge(merged) })
    // The notes of a locked folder are not named there.
    val hidden = merged.renamed(locks::hide)
    if (hidden.same(server)) return
    cloud.checkOwn(Prefs.ROOT)
    cloud.mkdir(Prefs.ROOT)
    try {
        cloud.putIf(STATE, hidden.toJson().toByteArray(), entry?.tag)
    } catch (e: Cloud.Changed) {
        AppLog.write("pins", "changed meanwhile")
    }
}

/** One at a time, or an older message could be written over a newer one. */
private val telling = Any()

/** Gives each paired computer the keys of the folders locked now, encrypted for it alone. */
fun tellComputers(cloud: Cloud, locks: LockBook, notes: String): Unit = synchronized(telling) {
    if (!locks.untold) return
    val version = locks.version
    val messages = locks.messages(notes)
    cloud.checkOwn(Prefs.ROOT)
    cloud.mkdir(Prefs.ROOT)
    cloud.mkdir(BRIDGES)
    for ((id, data) in messages) cloud.put("$BRIDGES/$id.json", data)
    locks.told(messages.keys, version)
}
