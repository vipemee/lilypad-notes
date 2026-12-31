package io.github.vipemee.lilypad

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.RecoveryKey
import io.github.vipemee.pond.ui.Page
import io.github.vipemee.pond.ui.ask
import io.github.vipemee.pond.ui.card
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.padded
import io.github.vipemee.pond.R as PondR

/** Encrypts the folder [name], at the top of the notes folder, once the user knows what that means. */
fun AppCompatActivity.lockFolder(name: String) {
    if (!mayWrite()) return
    val locks = app.locks ?: return
    // Else there would be two recovery keys to keep.
    val other = locks.isEmpty && locks.foreign(Prefs.folder(this)).isNotEmpty()
    val text = getString(R.string.lock_text, name) + if (other) "\n\n" + getString(R.string.lock_other_key) else ""
    MaterialAlertDialogBuilder(this).setTitle(R.string.lock_folder).setMessage(text)
        .setPositiveButton(R.string.lock) { _, _ ->
            library.lock(name)
            send()
            if (!locks.noted) showRecoveryKey()
        }
        .setNegativeButton(PondR.string.pond_cancel, null).show()
}

fun AppCompatActivity.unlockFolder(name: String) {
    if (!mayWrite()) return
    confirm(getString(R.string.unlock_text, name), getString(R.string.unlock)) {
        library.unlock(name)
        send()
    }
}

/** The key that opens the locked folders on another phone; not in screenshots nor in the list of recent apps. */
fun AppCompatActivity.showRecoveryKey() {
    val locks = app.locks ?: return
    if (locks.isEmpty) return
    val keys = locks.recoveryKeys().joinToString("\n\n")
    val key = label(keys, size = 18f).apply {
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        setPadding(0, 24, 0, 24)
    }
    val views = arrayListOf(label(getString(R.string.recovery_text), size = 14f), key)
    if (!locks.noted) views.add(label(getString(R.string.lock_computer), muted = true, size = 14f)) // the first folder
    val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.recovery_key)
        .setView(ScrollView(this).apply { addView(padded(*views.toTypedArray())) })
        .setPositiveButton(R.string.recovery_noted) { _, _ ->
            locks.noted = true
            library.touch()
        }
        .setNegativeButton(R.string.recovery_later, null)
        .setNeutralButton(R.string.recovery_copy, null).create()
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.show()
    // Set here, not in the builder: the key stays on screen once copied.
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { copySecret(getString(R.string.recovery_key), keys) }
}

/** Copies [text], which Android is asked not to show in its preview of the clipboard. */
private fun AppCompatActivity.copySecret(name: String, text: String) {
    val clip = ClipData.newPlainText(name, text)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    // From Android 13 on, the system says it itself.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) say(R.string.recovery_copied)
}

/** For folders locked on another phone. */
fun AppCompatActivity.enterRecoveryKey() {
    ask(getString(R.string.recovery_enter), getString(R.string.recovery_key), "", TEXT_AS_TYPED) { typed ->
        val master = RecoveryKey.read(typed) ?: return@ask say(R.string.recovery_wrong)
        library.recover(master) { result ->
            when (result.getOrNull()) {
                null -> say(R.string.sync_offline)
                false -> say(R.string.recovery_other)
                true -> {
                    app.locks?.noted = true
                    say(R.string.recovery_done)
                    app.syncAll(full = true)
                }
            }
        }
    }
}

private const val TEXT_AS_TYPED = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
    android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS

/** The part of the settings about locked folders. */
fun AppCompatActivity.lockSettings(page: Page) {
    val locks = runCatching { app.locks }.getOrNull() ?: return
    page.heading(getString(R.string.locked_folders))
    page.note(getString(R.string.locked_explain))
    if (!locks.isEmpty) page.add(card(getString(R.string.recovery_key), getString(R.string.recovery_show), onClick = { showRecoveryKey() }))
    page.add(card(getString(R.string.recovery_enter), getString(R.string.recovery_enter_why), onClick = { enterRecoveryKey() }))
}

/** What a long press on the folder [path] offers besides the rest. */
fun AppCompatActivity.lockChoice(path: String): Pair<Int, () -> Unit>? = when {
    Paths.parent(path).isNotEmpty() -> null
    library.isLocked(path) -> R.string.unlock_folder to { unlockFolder(path) }
    else -> R.string.lock_folder to { lockFolder(path) }
}
