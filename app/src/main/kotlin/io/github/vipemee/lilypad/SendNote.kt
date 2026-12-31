package io.github.vipemee.lilypad

import android.content.ClipData
import android.content.Intent
import android.text.InputType
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.pond.ui.input
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.padded
import java.io.File
import io.github.vipemee.pond.R as PondR

/** Where the file to send is made. Only the last one is kept: it is a readable copy, also of an encrypted note. */
fun AppCompatActivity.fileToSend(path: String, extension: String): File {
    val folder = File(cacheDir, "open/sent")
    folder.deleteRecursively()
    folder.mkdirs()
    return File(folder, Paths.title(path) + "." + extension)
}

/** To the app of the user's choice. */
fun AppCompatActivity.sendFile(file: File, type: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        startActivity(Intent.createChooser(send, getString(R.string.send_note)))
    }.onFailure { say(R.string.no_app) }
}

/** For how many the recipe is, [from] when it says so, and for how many it is wanted. */
fun AppCompatActivity.askServings(from: Int?, to: Int?, done: (from: Int, to: Int) -> Unit) {
    val written = input(getString(R.string.servings_number), from?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
    val wanted = input(getString(R.string.servings_number), to?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
    MaterialAlertDialogBuilder(this).setTitle(R.string.servings)
        .setView(
            padded(
                label(getString(if (from == null) R.string.servings_from_unknown else R.string.servings_from)), written,
                label(getString(R.string.servings_to)), wanted,
                label(getString(R.string.servings_note), muted = true, size = 13f),
            ),
        )
        .setPositiveButton(PondR.string.pond_ok) { _, _ ->
            val a = written.text.toString().toIntOrNull() ?: 0
            val b = wanted.text.toString().toIntOrNull() ?: 0
            if (a in 1..MAX_SERVINGS && b in 1..MAX_SERVINGS) done(a, b) else say(R.string.servings_invalid)
        }
        .setNegativeButton(PondR.string.pond_cancel, null).show()
    (if (from == null) written else wanted).requestFocus()
}

/** Three digits, as what is read in a recipe. */
const val MAX_SERVINGS = 999
