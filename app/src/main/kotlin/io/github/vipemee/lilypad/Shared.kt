package io.github.vipemee.lilypad

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.AesGcm
import io.github.vipemee.lilypad.core.Editable
import io.github.vipemee.lilypad.core.Links
import io.github.vipemee.lilypad.core.Names
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.ShareKeys
import io.github.vipemee.lilypad.core.ShareLocal
import io.github.vipemee.lilypad.core.ShareMemory
import io.github.vipemee.lilypad.core.ShareRemote
import io.github.vipemee.lilypad.core.ShareSync
import io.github.vipemee.lilypad.core.TooLarge
import io.github.vipemee.lilypad.core.Sorting
import io.github.vipemee.pond.Cloud
import io.github.vipemee.pond.GroupState
import io.github.vipemee.pond.GroupView
import io.github.vipemee.pond.Pond
import io.github.vipemee.pond.SyncWork
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.card
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.groupMark
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.sharedHeading
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/*
 * The folder a group shares. What the phone knows of it is kept with the group (encrypted, by pond-kit):
 * "folder" (in the notes folder), "notes" (the notes folder it is in), "outside" (send pictures from outside
 * it), "sid" (which sharing this is), "memory", and what the last exchange has to tell ("stopped", "gone").
 * When the creator stops: "ending" on their phone until it is told to the others, "ended" (the folder's name)
 * on the phones of the members.
 *
 * Each sharing has its own place in the group folder (the group folder itself for one begun in beta3), so that
 * nothing of an earlier one is taken for part of the next.
 */

/** The creator says there which folder is shared; encrypted like the rest. */
private const val ANNOUNCE = "share.bin"
/** Where this account put each shared folder, so that its other phone uses the same one. */
private const val PLACES = "${Prefs.ROOT}/shares.json"

/** Groups the user agreed to many deletions for, until the next exchange. */
val allowedDeletions: MutableSet<String> = ConcurrentHashMap.newKeySet()

private fun announceAad(groupId: String, epoch: Long) = "$groupId/$ANNOUNCE@$epoch".toByteArray()

/** What the creator says: the shared folder, or that it is not shared any more. */
private class Announce(val sid: String, val name: String, val stopped: Boolean, val locked: Boolean)

private val SID = Regex("[0-9a-f]{16}|")

private fun newSid() = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

private fun place(group: GroupState, sid: String) = if (sid.isEmpty()) group.folder else "${group.folder}/s-$sid"

private fun tell(cloud: Cloud, group: GroupState, says: JSONObject) {
    val key = group.keys[group.epoch] ?: throw IOException("no key")
    val head = ByteBuffer.allocate(8).putLong(group.epoch).array()
    cloud.put("${group.folder}/$ANNOUNCE", head + AesGcm.seal(key, says.toString().toByteArray(), announceAad(group.groupId, group.epoch)))
}

/** Null when nothing was said, or nothing this phone can read yet. */
private fun heard(cloud: Cloud, group: GroupState): Announce? {
    if (cloud.list(group.folder).none { it.name == ANNOUNCE }) return null
    val sealed = cloud.get("${group.folder}/$ANNOUNCE", 65536)
    val epoch = ByteBuffer.wrap(sealed, 0, 8).long
    val key = group.keys[epoch] ?: return null
    val o = JSONObject(String(AesGcm.open(key, sealed.copyOfRange(8, sealed.size), announceAad(group.groupId, epoch))))
    val sid = o.optString("id")
    if (!SID.matches(sid)) return null
    return Announce(sid, o.optString("name"), o.optBoolean("stopped"), o.optBoolean("locked"))
}

/** Whether one of the folders is the other or holds it. */
fun overlap(a: String, b: String) = a == b || a.startsWith("$b/") || b.startsWith("$a/")

/** The files of the shared folder [root] as the library has them, plus the pictures sent along. */
private class LocalFolder(
    private val library: Library,
    private val root: String,
    /** Whether pictures outside the folder are sent along; only the one who shares does. */
    private val outside: Boolean,
    /** False once the notes folder is another: nothing is then read nor written for this share. */
    private val there: () -> Boolean,
) : ShareLocal {
    private fun full(path: String): String {
        if (!there()) throw IOException("the notes folder changed")
        return Paths.resolve(root, path, decode = false) ?: throw IOException("refused path")
    }

    override fun files(): Set<String> {
        if (!there()) throw IOException("the notes folder changed")
        val all = library.files()
        val inside = all.filter { it.startsWith("$root/") }.map { it.removePrefix("$root/") }.toSet()
        return if (outside) inside + outsideFiles(library, root).first else inside
    }

    override fun read(path: String): ByteArray? = library.current(full(path))

    override fun write(path: String, data: ByteArray) {
        val at = full(path)
        if (path.startsWith("../") && library.isFile(at)) return // never replaced
        library.receive(at, data)
    }

    override fun delete(path: String) {
        if (!path.startsWith("../")) library.delete(full(path))
    }
}

/**
 * The pictures and attachments outside [folder] that its notes show: those that can be sent along (one level
 * up, where the same link leads for the others too), and those that cannot.
 */
fun outsideFiles(library: Library, folder: String): Pair<List<String>, List<String>> {
    val files = library.files().toSet()
    val up = Paths.parent(folder)
    val can = LinkedHashSet<String>()
    val cannot = LinkedHashSet<String>()
    for (note in files.filter { it.startsWith("$folder/") && Paths.isNote(it) }) {
        val text = library.text(note) ?: continue
        for (target in Links.targets(text, Paths.parent(note), files)) {
            if (target.startsWith("$folder/") || Paths.isNote(target)) continue
            if (up.isEmpty()) can.add("../$target")
            else if (target.startsWith("$up/")) can.add("../" + target.removePrefix("$up/"))
            else cannot.add(target)
        }
    }
    return can.toList() to cannot.toList()
}

private class GroupFolder(private val cloud: Cloud, private val root: String, private val maxBytes: Int) : ShareRemote {
    override fun list(folder: String) = cloud.list("$root/$folder").map { it.name to it.tag }
    override fun get(path: String) = cloud.get("$root/$path", maxBytes)
    override fun put(path: String, data: ByteArray) = cloud.put("$root/$path", data)
    override fun mkdir(folder: String) = cloud.mkdir("$root/$folder")
}

/** The exchange of the shared folders, after each group is brought up to date. */
class ShareWork(private val context: Context, private val changed: AtomicBoolean) : SyncWork {
    override fun exchange(session: Pond.Session, group: GroupState) {
        val library = context.library
        val pond = context.app.pond
        var data = pond.data(group.groupId)?.let { JSONObject(it.toString()) } ?: JSONObject()
        val cloud = session.cloud
        val bases = File(context.filesDir, "shared/${group.groupId}")
        if (data.optBoolean("ending")) {
            end(cloud, group, data.optString("sid"))
            bases.deleteRecursively()
            pond.setData(group.groupId, JSONObject())
            return
        }
        val said = if (group.isCreator) null else heard(cloud, group)
        var folder = data.optString("folder")
        // Stopped, or stopped and begun again: the copy here stays as it is, and is nobody else's concern.
        if (folder.isNotEmpty() && said != null && (said.stopped || said.sid != data.optString("sid"))) {
            data = JSONObject().put("ended", folder)
            pond.setData(group.groupId, data)
            bases.deleteRecursively()
            allowedDeletions.remove(group.groupId)
            folder = ""
        }
        // Only from a listing that was read whole: a file that is merely missing from it is not a deletion.
        if (!library.complete || !library.writable) return
        if (folder.isEmpty()) {
            if (said == null || said.stopped) return
            folder = receiveFolder(cloud, group, said) ?: return
            data = JSONObject().put("folder", folder).put("notes", Prefs.folder(context)).put("sid", said.sid)
            pond.setData(group.groupId, data)
            changed.set(true)
        } else if (!group.isCreator && said == null) {
            return
        }
        val sid = data.optString("sid")
        val notes = Prefs.folder(context)
        // Renamed or moved on this account's other phone.
        if (data.optString("notes") == notes && library.items[folder]?.isFolder != true) {
            val other = places(cloud).optJSONObject(group.groupId)?.takeIf { it.optString("sid") == sid && it.optString("notes") == notes }?.optString("folder")
            if (other != null && library.items[other]?.isFolder == true) {
                folder = other
                data.put("folder", folder)
                pond.setData(group.groupId, data)
            }
        }
        if (data.optString("notes") != notes) {
            folder = carry(cloud, group, data) ?: return
            changed.set(true)
        }
        // Locked for one, locked for all: each account encrypts its own copy, with its own key. Once: the user may unlock it.
        if (said?.locked == true && !data.optBoolean("lockedOnce") && '/' !in folder && !library.isAway(folder)) {
            if (!library.isLocked(folder)) {
                library.lock(folder)
                changed.set(true)
            }
            data.put("lockedOnce", true)
            pond.setData(group.groupId, data)
        }
        if (group.isCreator) announce(cloud, group, folder, data)
        val full = System.currentTimeMillis() - data.optLong("fullAt") !in 0 until Setting.FULL_CHECK_HOURS.get(context) * 3_600_000L
        // Told once, and again from time to time should the file have gone.
        val placed = "$sid:${Prefs.folder(context)}:$folder"
        if ((full || data.optString("placed") != placed) && rememberPlace(cloud, group.groupId, sid, folder)) data.put("placed", placed)

        val memory = ShareMemory.fromJson(data.optJSONObject("memory"))
        val root = place(group, sid)
        if (sid.isNotEmpty() && group.isCreator && full) cloud.mkdir(root)
        val keys = object : ShareKeys {
            override val epoch get() = group.epoch
            override fun key(epoch: Long) = group.keys[epoch]
        }
        val max = Setting.MAX_FILE_MB.get(context) * 1024 * 1024
        val sync = ShareSync(
            if (sid.isEmpty()) group.groupId else "${group.groupId}/$sid", group.memberId, group.members.map { it.id }.toSet(),
            // A file holds its content encoded as text, with some overhead.
            GroupFolder(cloud, root, max / 3 * 4 + 65536),
            LocalFolder(library, folder, group.isCreator && data.optBoolean("outside")) {
                Prefs.folder(context) == notes && pond.data(group.groupId)?.optString("folder") == folder
            },
            memory, keys, bases, group.isCreator, Setting.REMOVE_PERCENT.get(context),
            allow = group.groupId in allowedDeletions,
            // Folders that seem unchanged are all the same looked into from time to time.
            full = full,
            progress = library::sharing,
            failure = { AppLog.error("share", it) },
            parallel = Setting.PARALLEL.get(context),
        )
        try {
            val result = sync.run()
            sync.prune()
            data.put("stopped", result.stopped).put("gone", result.folderGone)
            if (result.stopped == 0) allowedDeletions.remove(group.groupId)
            if (full && sync.complete) data.put("fullAt", System.currentTimeMillis())
        } finally {
            // Also after a failure: what was done is remembered, and sent on to the own notes folder.
            val result = sync.result
            AppLog.write("share", "applied ${result.applied}, sent ${result.sent}, failed ${result.failed}, conflicts ${result.conflicts.size}, unreadable ${result.unreadable}, stopped ${result.stopped}")
            if (result.applied > 0) changed.set(true)
            library.shareFailed = result.failed
            library.sharing(0, 0)
            data.put("memory", memory.toJson())
            // Renamed or stopped by the user meanwhile: that stays.
            val now = pond.data(group.groupId)?.optString("folder").orEmpty()
            if (now.isNotEmpty()) pond.setData(group.groupId, data.put("folder", now))
        }
    }

    private fun announce(cloud: Cloud, group: GroupState, folder: String, data: JSONObject) {
        val sid = data.optString("sid")
        val locked = context.library.isLocked(folder)
        val mark = "${group.epoch}:$sid:$folder${if (locked) ":locked" else ""}"
        if (data.optString("announced") == mark) return
        // The name it was shared under, also when it had to take another one here.
        tell(cloud, group, JSONObject().put("name", data.optString("name").ifEmpty { Paths.name(folder) }).put("id", sid).put("locked", locked))
        data.put("announced", mark)
    }

    /** Tells the members that sharing has stopped, then removes what was exchanged. Their copies stay. */
    private fun end(cloud: Cloud, group: GroupState, sid: String) {
        // Told first: nobody is to write there any more.
        tell(cloud, group, JSONObject().put("stopped", true).put("id", sid))
        val there = cloud.list(group.folder).map { it.name }.toSet()
        val gone = if (sid.isEmpty()) listOf("objects", "blobs") else listOf("s-$sid")
        for (name in gone) if (name in there) cloud.delete("${group.folder}/$name")
    }

    /**
     * The notes folder is another one than the shared folder is in: a copy of it is made in the new one, where
     * the sharing goes on with what it remembers, so that nothing looks deleted or new. The former folder is
     * only read. A folder of that name with anything else in it is left alone, since its files would be given to
     * the group. Returns the folder; null when there is nothing to copy. Any failure: again at the next round.
     */
    private fun carry(cloud: Cloud, group: GroupState, data: JSONObject): String? {
        val library = context.library
        val pond = context.app.pond
        val notes = Prefs.folder(context)
        val from = data.optString("notes")
        val folder = data.optString("folder")
        if (from.isEmpty() || Prefs.cleanFolder(from) != from || overlap(from, notes)) return null
        Prefs.addFormer(context, from)
        val source = library.notes(cloud, from)

        val files = ArrayList<String>()
        fun walk(under: String, depth: Int) {
            for (e in source.list(if (under.isEmpty()) folder else "$folder/$under")) {
                if (!Paths.isSafeName(e.name) || Paths.isHidden(e.name)) continue
                val path = Paths.join(under, e.name)
                if (!e.isFolder) files.add(path) else if (depth < 32) walk(path, depth + 1)
            }
        }
        walk("", 0)
        if (files.isEmpty()) return null

        var to = data.optString("carryTo")
        if (to.isEmpty() || data.optString("carryIn") != notes) {
            // Where this account's other phone has put it already; else the same name, when nothing else is there.
            val other = places(cloud).optJSONObject(group.groupId)
                ?.takeIf { it.optString("sid") == data.optString("sid") && it.optString("notes") == notes }
                ?.optString("folder")?.takeIf { library.items[it]?.isFolder == true }
            val alike = library.items[folder]?.isFolder == true && library.files().filter { it.startsWith("$folder/") }.all { path ->
                val rel = path.removePrefix("$folder/")
                rel in files && library.current(path)?.contentEquals(source.get("$folder/$rel")) == true
            }
            to = other ?: folder.takeIf { alike }
                ?: library.createFolder(Paths.parent(folder), Paths.name(folder)) ?: return null
            val locks = context.app.locks!!
            if (locks.key("$from/${folder.substringBefore('/')}") != null && !library.isLocked(to)) library.lock(to.substringBefore('/'))
            data.put("carryTo", to).put("carryIn", notes)
            pond.setData(group.groupId, data)
        }

        val memory = ShareMemory.fromJson(data.optJSONObject("memory"))
        fun copy(origin: String, target: String) {
            if (!library.isFile(target)) library.receive(target, source.get(origin))
        }
        for (rel in files) {
            try {
                copy("$folder/$rel", "$to/$rel")
            } catch (e: TooLarge) {
                // Left out only when the group never had it: else it would look deleted.
                if (rel in memory.files) throw e
            }
        }
        // Pictures from outside the folder that came with it.
        for ((rel, version) in memory.files) {
            if (!rel.startsWith("../") || version.deleted) continue
            val origin = Paths.resolve(folder, rel, decode = false) ?: continue
            val target = Paths.resolve(to, rel, decode = false) ?: continue
            try {
                copy(origin, target)
            } catch (e: Cloud.NotFound) {
                AppLog.error("share", e)
            }
        }
        data.put("name", data.optString("name").ifEmpty { Paths.name(folder) }).put("folder", to).put("notes", notes)
        data.remove("carryTo")
        data.remove("carryIn")
        pond.setData(group.groupId, data)
        AppLog.write("share", "copied ${files.size} files to the new notes folder")
        return to
    }

    /** The folder for what another shares, made on this phone; null when nothing is shared yet. */
    private fun receiveFolder(cloud: Cloud, group: GroupState, said: Announce): String? {
        val name = Names.clean(said.name)?.takeIf { !Paths.isHidden(it) } ?: return null
        val library = context.library
        // Put there by this account's other phone.
        places(cloud).optJSONObject(group.groupId)?.let { place ->
            val there = place.optString("folder")
            val same = place.optString("sid") == said.sid && place.optString("notes") == Prefs.folder(context)
            if (same && library.items[there]?.isFolder == true) return there
        }
        // Never into a folder that is there already: its files would be given to the group.
        return library.createFolder("", name)
    }

    private fun places(cloud: Cloud): JSONObject = runCatching {
        if (cloud.list(Prefs.ROOT).none { it.name == "shares.json" }) JSONObject() else JSONObject(String(cloud.get(PLACES, 1_000_000)))
    }.getOrDefault(JSONObject()).also { all ->
        val locks = context.app.locks
        all.keys().forEach { id -> all.optJSONObject(id)?.let { it.put("folder", locks?.show(it.optString("folder")) ?: it.optString("folder")) } }
    }

    /** False when it could not be written: tried again at the next round. */
    private fun rememberPlace(cloud: Cloud, groupId: String, sid: String, folder: String): Boolean {
        return try {
            val all = places(cloud)
            val notes = Prefs.folder(context)
            all.optJSONObject(groupId)?.let { if (it.optString("folder") == folder && it.optString("notes") == notes && it.optString("sid") == sid) return true }
            all.put(groupId, JSONObject().put("folder", folder).put("notes", notes).put("sid", sid))
            // The names in a locked folder are not told.
            all.keys().forEach { id -> all.optJSONObject(id)?.let { it.put("folder", context.app.locks!!.hide(it.optString("notes"), it.optString("folder"))) } }
            cloud.checkOwn(Prefs.ROOT)
            cloud.mkdir(Prefs.ROOT)
            cloud.put(PLACES, all.toString().toByteArray())
            true
        } catch (e: IOException) {
            AppLog.error("share", e)
            false
        }
    }
}

// ── the mark in the lists ─────────────────────────────────────────────────

/** The folders of the notes folder in use that are shared, by this account or with it, each with its group. */
fun Context.sharedGroups(): Map<String, GroupView> {
    val pond = app.pond
    return pond.views.mapNotNull { view ->
        val data = pond.data(view.id) ?: return@mapNotNull null
        data.optString("folder").takeIf { it.isNotEmpty() && data.optString("notes") == Prefs.folder(this) }?.let { it to view }
    }.toMap()
}

fun Context.sharedFolders(): List<String> = sharedGroups().keys.toList()

/** The group that reaches [path], a file or a folder: one shared folder is never in another. */
fun groupOf(path: String, shared: Map<String, GroupView>): GroupView? =
    shared.entries.firstOrNull { isShared(path, listOf(it.key)) }?.value

/** The folder [from] is to be at [to]: what is shared in it goes on being shared. */
fun Context.sharedMoved(from: String, to: String) {
    val pond = app.pond
    for (view in pond.views) {
        val data = pond.data(view.id)?.let { JSONObject(it.toString()) } ?: continue
        val folder = data.optString("folder")
        if (folder.isEmpty() || data.optString("notes") != Prefs.folder(this) || !Paths.within(folder, from)) continue
        pond.setData(view.id, data.put("folder", Paths.rehome(folder, from, to)))
    }
}

/** Whether the shared [folder] came with pictures kept next to it: they would be lost if it moved alone. */
fun Context.sharedWithOutside(folder: String): Boolean = app.pond.views.any { view ->
    val data = app.pond.data(view.id)
    data != null && data.optString("folder") == folder &&
        ShareMemory.fromJson(data.optJSONObject("memory")).files.any { (path, version) -> path.startsWith("../") && !version.deleted }
}

/** Whether [path], a file or a folder, is one of the [shared] folders or in one. */
fun isShared(path: String, shared: List<String>) = shared.any { path == it || path.startsWith("$it/") }

/** In the colour of the group; read aloud, [description] names it. */
fun Context.sharedMark(group: GroupView, description: Int) = groupMark(group.color, getString(description, group.name))

/** [line] with the mark of what is shared before it. */
fun Context.marked(line: View, group: GroupView, description: Int) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    addView(sharedMark(group, description), LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) })
    addView(line)
}

// ── the row of a group's card ─────────────────────────────────────────────

/** The folders that can be shared: not one that another group shares, nor inside one, nor holding one. */
private fun choosable(context: Context, groupId: String): List<String> {
    val pond = context.app.pond
    val shared = pond.views.filter { it.id != groupId }.mapNotNull { pond.data(it.id)?.optString("folder")?.takeIf { f -> f.isNotEmpty() } }
    return context.library.items.values.filter { it.isFolder }.map { it.path }
        .filter { f -> shared.none { it == f || it.startsWith("$f/") || f.startsWith("$it/") } }
        // A folder of pictures only is not one of notes.
        .filter { f -> context.library.files().any { it.startsWith("$f/") && Paths.isNote(it) } }
        .sortedWith(Sorting.TITLES)
}

private fun AppCompatActivity.share(group: GroupView, folder: String, outside: Boolean) {
    confirm(getString(R.string.share_confirm, folder), getString(R.string.share_folder)) {
        pond.setData(group.id, JSONObject().put("folder", folder).put("notes", Prefs.folder(this)).put("outside", outside).put("sid", newSid()))
        app.syncAll()
        pond.changed()
    }
}

private fun AppCompatActivity.chooseFolder(group: GroupView) {
    if (!mayWrite()) return
    val folders = choosable(this, group.id)
    if (folders.isEmpty()) return say(R.string.share_no_folder)
    MaterialAlertDialogBuilder(this).setTitle(R.string.share_folder).setItems(folders.toTypedArray()) { _, i ->
        val folder = folders[i]
        val (can, cannot) = outsideFiles(library, folder)
        if (can.isEmpty() && cannot.isEmpty()) return@setItems share(group, folder, false)
        val text = StringBuilder()
        if (can.isNotEmpty()) text.append(getString(R.string.share_outside)).append("\n\n").append(can.joinToString("\n") { it.removePrefix("../") })
        if (cannot.isNotEmpty()) text.append("\n\n").append(getString(R.string.share_outside_cannot)).append("\n\n").append(cannot.joinToString("\n"))
        val dialog = MaterialAlertDialogBuilder(this).setTitle(folder).setMessage(text.toString().trim())
        if (can.isEmpty()) {
            dialog.setPositiveButton(R.string.share_folder) { _, _ -> share(group, folder, false) }
        } else {
            dialog.setPositiveButton(R.string.share_with_them) { _, _ -> share(group, folder, true) }
            dialog.setNegativeButton(R.string.share_without_them) { _, _ -> share(group, folder, false) }
        }
        dialog.setNeutralButton(io.github.vipemee.pond.R.string.pond_cancel, null).show()
    }.show()
}

private fun AppCompatActivity.stopSharing(group: GroupView, folder: String) {
    confirm(getString(R.string.share_stop_confirm, folder), getString(R.string.share_stop)) {
        val sid = pond.data(group.id)?.optString("sid").orEmpty()
        pond.setData(group.id, JSONObject().put("ending", true).put("sid", sid))
        allowedDeletions.remove(group.id)
        app.syncAll()
        pond.changed()
    }
}

/** What the group shares: the name of the folder, not all that is in it. */
fun sharedRows(activity: Activity, group: GroupView): List<View> {
    if (!group.joined || activity !is AppCompatActivity) return emptyList()
    val data = activity.app.pond.data(group.id)
    val folder = data?.optString("folder").orEmpty()
    val rows = arrayListOf<View>(activity.sharedHeading())
    if (folder.isNotEmpty()) {
        rows.add(activity.card(folder, activity.getString(R.string.shared_whole), start = activity.sharedMark(group, R.string.shared_mark_folder)))
        if (data!!.optString("notes") != Prefs.folder(activity)) {
            rows.add(activity.label(activity.getString(R.string.shared_elsewhere, data.optString("notes")), muted = true, size = 13f))
        }
        if (data.optBoolean("gone")) rows.add(activity.label(activity.getString(R.string.shared_gone), muted = true, size = 13f))
        val stopped = data.optInt("stopped")
        if (stopped > 0) {
            rows.add(activity.label(activity.getString(R.string.shared_stopped, stopped), size = 14f))
            rows.add(
                activity.button(activity.getString(R.string.removals_go), outlined = true) {
                    allowedDeletions.add(group.id)
                    activity.app.syncAll()
                },
            )
        }
        rows.add(activity.label(activity.getString(if (activity.library.isLocked(folder)) R.string.shared_locked else R.string.shared_readable), muted = true, size = 13f))
        if (group.isCreator) rows.add(activity.button(activity.getString(R.string.share_stop), outlined = true) { activity.stopSharing(group, folder) })
    } else if (data?.optBoolean("ending") == true) {
        rows.add(activity.label(activity.getString(R.string.share_stopping), muted = true, size = 13f))
    } else if (group.isCreator) {
        rows.add(activity.button(activity.getString(R.string.share_folder), outlined = true) { activity.chooseFolder(group) })
    } else {
        val ended = data?.optString("ended").orEmpty()
        if (ended.isNotEmpty()) rows.add(activity.label(activity.getString(R.string.share_ended, ended), size = 14f))
        rows.add(activity.label(activity.getString(R.string.shared_nothing), muted = true, size = 13f))
    }
    if (!activity.library.writable) rows.add(activity.label(activity.getString(R.string.shared_read_only), size = 14f))
    return rows
}
