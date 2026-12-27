package io.github.vipemee.lilypad

import android.app.Activity
import android.content.Context
import android.view.View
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
import io.github.vipemee.lilypad.core.Sorting
import io.github.vipemee.pond.Cloud
import io.github.vipemee.pond.GroupState
import io.github.vipemee.pond.GroupView
import io.github.vipemee.pond.Pond
import io.github.vipemee.pond.SyncWork
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.label
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/*
 * The folder a group shares. What the phone knows of it is kept with the group (encrypted, by pond-kit):
 * "folder" (in the notes folder), "notes" (the notes folder it is in), "outside" (send pictures from outside
 * it), "memory", and what the last exchange has to tell ("stopped", "gone").
 */

/** The creator says there which folder is shared; encrypted like the rest. */
private const val ANNOUNCE = "share.bin"
/** Where this account put each shared folder, so that its other phone uses the same one. */
private const val PLACES = "${Prefs.ROOT}/shares.json"

/** Groups the user agreed to many deletions for, until the next exchange. */
val allowedDeletions: MutableSet<String> = ConcurrentHashMap.newKeySet()

private fun announceAad(groupId: String, epoch: Long) = "$groupId/$ANNOUNCE@$epoch".toByteArray()

/** The files of the shared folder [root] as the library has them, plus the pictures sent along. */
private class LocalFolder(
    private val library: Library,
    private val root: String,
    /** Whether pictures outside the folder are sent along; only the one who shares does. */
    private val outside: Boolean,
) : ShareLocal {
    private fun full(path: String) = Paths.resolve(root, path, decode = false) ?: throw IOException("refused path")

    override fun files(): Set<String> {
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
        // Only from a listing that was read whole: a file that is merely missing from it is not a deletion.
        if (!library.complete || !library.writable) return
        val pond = context.app.pond
        val data = pond.data(group.groupId)?.let { JSONObject(it.toString()) } ?: JSONObject()
        val cloud = session.cloud
        var folder = data.optString("folder")
        if (folder.isEmpty()) {
            if (group.isCreator) return
            folder = receiveFolder(cloud, group) ?: return
            data.put("folder", folder).put("notes", Prefs.folder(context))
            pond.setData(group.groupId, data)
            changed.set(true)
        }
        if (data.optString("notes") != Prefs.folder(context)) return
        if (group.isCreator) announce(cloud, group, folder, data)
        rememberPlace(cloud, group.groupId, folder)

        val memory = ShareMemory.fromJson(data.optJSONObject("memory"))
        val bases = File(context.filesDir, "shared/${group.groupId}")
        val keys = object : ShareKeys {
            override val epoch get() = group.epoch
            override fun key(epoch: Long) = group.keys[epoch]
        }
        val max = Setting.MAX_FILE_MB.get(context) * 1024 * 1024
        val sync = ShareSync(
            group.groupId, group.memberId, group.members.map { it.id }.toSet(),
            // A file holds its content encoded as text, with some overhead.
            GroupFolder(cloud, group.folder, max / 3 * 4 + 65536),
            LocalFolder(library, folder, group.isCreator && data.optBoolean("outside")),
            memory, keys, bases, group.isCreator, Setting.REMOVE_PERCENT.get(context),
            allow = group.groupId in allowedDeletions,
        )
        try {
            val result = sync.run()
            sync.prune()
            AppLog.write("share", "applied ${result.applied}, sent ${result.sent}, conflicts ${result.conflicts.size}, unreadable ${result.unreadable}, stopped ${result.stopped}")
            data.put("stopped", result.stopped).put("gone", result.folderGone)
            if (result.stopped == 0) allowedDeletions.remove(group.groupId)
            if (result.applied > 0) changed.set(true)
        } finally {
            // Also after a failure: what was done is remembered.
            data.put("memory", memory.toJson())
            pond.setData(group.groupId, data)
        }
    }

    private fun announce(cloud: Cloud, group: GroupState, folder: String, data: JSONObject) {
        val mark = "${group.epoch}:$folder"
        if (data.optString("announced") == mark) return
        val key = group.keys[group.epoch] ?: return
        val plain = JSONObject().put("name", Paths.name(folder)).toString().toByteArray()
        val head = ByteBuffer.allocate(8).putLong(group.epoch).array()
        cloud.put("${group.folder}/$ANNOUNCE", head + AesGcm.seal(key, plain, announceAad(group.groupId, group.epoch)))
        data.put("announced", mark)
    }

    /** The folder for what another shares, made on this phone; null when nothing is shared yet. */
    private fun receiveFolder(cloud: Cloud, group: GroupState): String? {
        if (cloud.list(group.folder).none { it.name == ANNOUNCE }) return null
        val sealed = cloud.get("${group.folder}/$ANNOUNCE", 65536)
        val epoch = ByteBuffer.wrap(sealed, 0, 8).long
        val key = group.keys[epoch] ?: return null
        val plain = AesGcm.open(key, sealed.copyOfRange(8, sealed.size), announceAad(group.groupId, epoch))
        val name = Names.clean(JSONObject(String(plain)).getString("name"))?.takeIf { !Paths.isHidden(it) } ?: return null
        val library = context.library
        // Put there by this account's other phone.
        places(cloud).optJSONObject(group.groupId)?.let { place ->
            val there = place.optString("folder")
            if (place.optString("notes") == Prefs.folder(context) && library.items[there]?.isFolder == true) return there
        }
        // Never into a folder that is there already: its files would be given to the group.
        return library.createFolder("", name)
    }

    private fun places(cloud: Cloud): JSONObject = runCatching {
        if (cloud.list(Prefs.ROOT).none { it.name == "shares.json" }) JSONObject() else JSONObject(String(cloud.get(PLACES, 1_000_000)))
    }.getOrDefault(JSONObject())

    private fun rememberPlace(cloud: Cloud, groupId: String, folder: String) {
        try {
            val all = places(cloud)
            val notes = Prefs.folder(context)
            all.optJSONObject(groupId)?.let { if (it.optString("folder") == folder && it.optString("notes") == notes) return }
            all.put(groupId, JSONObject().put("folder", folder).put("notes", notes))
            cloud.checkOwn(Prefs.ROOT)
            cloud.mkdir(Prefs.ROOT)
            cloud.put(PLACES, all.toString().toByteArray())
        } catch (e: IOException) {
            AppLog.error("share", e)
        }
    }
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
        val data = pond.data(group.id)?.let { JSONObject(it.toString()) } ?: JSONObject()
        pond.setData(group.id, data.put("folder", folder).put("notes", Prefs.folder(this)).put("outside", outside))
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

fun sharedRows(activity: Activity, group: GroupView): List<View> {
    if (!group.joined || activity !is AppCompatActivity) return emptyList()
    val data = activity.app.pond.data(group.id)
    val folder = data?.optString("folder").orEmpty()
    val rows = ArrayList<View>()
    if (folder.isNotEmpty()) {
        rows.add(activity.label(activity.getString(R.string.shared_folder, folder)))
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
        rows.add(activity.label(activity.getString(R.string.shared_readable), muted = true, size = 13f))
    } else if (group.isCreator) {
        rows.add(activity.button(activity.getString(R.string.share_folder), outlined = true) { activity.chooseFolder(group) })
    } else {
        rows.add(activity.label(activity.getString(R.string.shared_nothing), muted = true, size = 13f))
    }
    if (!activity.library.writable) rows.add(activity.label(activity.getString(R.string.shared_read_only), size = 14f))
    return rows
}
