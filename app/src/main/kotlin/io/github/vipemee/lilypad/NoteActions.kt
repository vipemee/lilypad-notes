package io.github.vipemee.lilypad

import android.content.Intent
import android.text.InputType
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Names
import io.github.vipemee.lilypad.core.Sorting
import io.github.vipemee.pond.ui.ask
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.padded
import io.github.vipemee.pond.R as PondR

fun AppCompatActivity.say(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

/** True when the notes folder may be changed; else says why and offers the settings. */
fun AppCompatActivity.mayWrite(): Boolean {
    if (library.writable) return true
    MaterialAlertDialogBuilder(this).setTitle(R.string.read_only)
        .setMessage(getString(R.string.read_only_text, Prefs.folder(this)))
        .setPositiveButton(R.string.settings) { _, _ -> startActivity(Intent(this, SettingsActivity::class.java)) }
        .setNegativeButton(PondR.string.pond_cancel, null).show()
    return false
}

/** Asks for the server after a change made here; after a sync still running, which may have missed it. */
fun AppCompatActivity.send() = app.syncAll()

/** What "+" makes: a blank note, a recipe that asks for its ingredients, or a folder. */
fun AppCompatActivity.addNew(folder: String) {
    if (!mayWrite()) return
    val kinds = arrayOf(getString(R.string.blank_note), getString(R.string.recipe_note), getString(R.string.new_folder))
    MaterialAlertDialogBuilder(this).setTitle(R.string.add_new)
        .setItems(kinds) { _, i -> if (i == 2) newFolder(folder) else nameNote(folder, kinds[i], recipe = i == 1) }.show()
}

private fun AppCompatActivity.nameNote(folder: String, kind: String, recipe: Boolean) {
    ask(kind, getString(R.string.name), "", TEXT) { name ->
        if (recipe) {
            val title = name.trim().replace(Regex("(?i)\\.md$"), "")
            return@ask if (Names.clean(title)?.takeIf { !Paths.isHidden(it) } == null) say(R.string.name_invalid) else startActivity(RecipeActivity.intent(this, folder, title))
        }
        val path = library.create(folder, name)
        if (path == null) say(R.string.name_invalid) else startActivity(EditActivity.intent(this, path))
    }
}

fun AppCompatActivity.newFolder(folder: String) {
    if (!mayWrite()) return
    ask(getString(R.string.new_folder), getString(R.string.name), "", TEXT) { name ->
        if (library.createFolder(folder, name) == null) say(R.string.name_invalid) else send()
    }
}

/** [done] gets the new path. */
fun AppCompatActivity.renameNote(path: String, done: (String) -> Unit) {
    if (!mayWrite()) return
    ask(getString(R.string.rename), getString(R.string.name), Paths.title(path), TEXT) { name ->
        val to = library.move(path, Paths.parent(path), name)
        if (to == null) {
            say(R.string.name_invalid)
        } else {
            send()
            done(to)
        }
    }
}

fun AppCompatActivity.moveNote(path: String, done: (String) -> Unit) {
    if (!mayWrite()) return
    val from = Paths.parent(path)
    val folders = (listOf("") + library.items.values.filter { it.isFolder && !library.isAway(it.path) }.map { it.path }.sortedWith(Sorting.TITLES)) - from
    if (folders.isEmpty()) return say(R.string.no_other_folder)
    val names = folders.map { it.ifEmpty { Prefs.folder(this) } }.toTypedArray()
    MaterialAlertDialogBuilder(this).setTitle(R.string.move_to).setItems(names) { _, i ->
        leaving(path, folders[i]) {
            val to = library.move(path, folders[i], Paths.name(path))
            if (to == null) {
                say(R.string.name_invalid)
            } else {
                send()
                done(to)
            }
        }
    }.show()
}

fun AppCompatActivity.deleteNote(path: String, done: () -> Unit) {
    if (!mayWrite()) return
    confirm(getString(R.string.delete_text, Paths.title(path)), getString(R.string.delete)) {
        library.delete(path)
        send()
        done()
    }
}

fun AppCompatActivity.renameFolder(path: String) {
    if (!mayWrite()) return
    ask(getString(R.string.rename), getString(R.string.name), Paths.name(path), TEXT) { name -> placeFolder(path, Paths.parent(path), name) }
}

private fun AppCompatActivity.placeFolder(path: String, folder: String, name: String) {
    if (library.items[path]?.isFolder != true) return // gone meanwhile
    val to = library.moveFolder(path, folder, name) { sharedMoved(path, it) }
    if (to == null) say(R.string.name_invalid) else if (to != path) send()
}

/** To another folder; asked first when that changes who can read it. */
fun AppCompatActivity.moveFolder(path: String) {
    if (!mayWrite()) return
    if (Paths.parent(path).isEmpty() && library.isLocked(path)) return tell(path, R.string.move_folder_locked)
    if (sharedWithOutside(path)) return tell(path, R.string.move_folder_outside)
    val from = Paths.parent(path)
    val folders = (listOf("") + library.items.values.filter { it.isFolder }.map { it.path }.sortedWith(Sorting.TITLES))
        .filter { it != from && !Paths.within(it, path) && !library.isAway(it) }
    if (folders.isEmpty()) return say(R.string.no_other_folder)
    val names = folders.map { it.ifEmpty { Prefs.folder(this) } }.toTypedArray()
    MaterialAlertDialogBuilder(this).setTitle(R.string.move_to).setItems(names) { _, i ->
        val to = folders[i]
        val shared = sharedFolders()
        fun sharing(place: String) = shared.firstOrNull { Paths.within(place, it) }
        val into = sharing(to)
        val out = sharing(from)
        when {
            // One shared folder in another would be sent twice.
            into != null && shared.any { Paths.within(it, path) } -> tell(path, R.string.move_folder_two)
            into != null && into != out -> confirm(getString(R.string.move_folder_in, Paths.name(path), into), getString(R.string.move)) { placeFolder(path, to, Paths.name(path)) }
            out != null && into != out -> confirm(getString(R.string.move_folder_out, Paths.name(path), out), getString(R.string.move)) { placeFolder(path, to, Paths.name(path)) }
            else -> leaving(path, to) { placeFolder(path, to, Paths.name(path)) }
        }
    }.show()
}

/** Out of a locked folder, what was encrypted becomes readable by the server: asked first. */
private fun AppCompatActivity.leaving(path: String, to: String, move: () -> Unit) {
    if (library.isLocked(path) && !library.isLocked(to)) confirm(getString(R.string.move_unlocks, Paths.name(path)), getString(R.string.move), move) else move()
}

internal fun AppCompatActivity.tell(path: String, text: Int) {
    MaterialAlertDialogBuilder(this).setTitle(Paths.name(path)).setMessage(text).setPositiveButton(PondR.string.pond_ok, null).show()
}

/** A folder with all it holds. One that is shared, or holds one that is, stays until sharing is stopped. */
fun AppCompatActivity.deleteFolder(path: String) {
    if (!mayWrite()) return
    val shared = sharedFolders()
    if (shared.any { Paths.within(it, path) }) return tell(path, R.string.delete_folder_shared)
    val (notes, others) = library.files().filter { Paths.within(it, path) }.partition { Paths.isNote(it) }
    val text = getString(R.string.delete_folder_text, Paths.name(path), notes.size, others.size) +
        if (isShared(path, shared)) "\n\n" + getString(R.string.delete_folder_others) else ""
    confirm(text, getString(R.string.delete)) {
        library.deleteFolder(path)
        send()
    }
}

/** Version, licence, and the licences of what is bundled. */
fun AppCompatActivity.about() {
    MaterialAlertDialogBuilder(this).setTitle(R.string.menu_about)
        .setMessage(getString(R.string.about_message, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        .setPositiveButton(PondR.string.pond_ok, null)
        .setNeutralButton(R.string.licences) { _, _ -> licences() }.show()
}

private fun AppCompatActivity.licences() {
    val files = LICENCES.flatMap { folder -> assets.list(folder).orEmpty().map { it to "$folder/$it" } }.sortedBy { it.first }
    val text = files.joinToString("\n\n\n") { (name, path) ->
        name.removeSuffix(".txt") + "\n\n" + assets.open(path).bufferedReader().use { it.readText() }
    }
    MaterialAlertDialogBuilder(this).setTitle(R.string.licences)
        .setView(ScrollView(this).apply { addView(padded(label(text, size = 12f))) })
        .setPositiveButton(PondR.string.pond_ok, null).show()
}

private val LICENCES = listOf("reader/vendor/licenses", "licenses")
private const val TEXT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
