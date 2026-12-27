package io.github.vipemee.lilypad

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Ingredients

/**
 * "Pick and send": the lines, all ticked, the user unticks what is at home, and the rest goes to the app of
 * their choice as plain text. Nothing goes through a server.
 */
fun AppCompatActivity.sendIngredients(lines: List<String>, title: String) {
    if (lines.isEmpty()) return say(R.string.no_ingredients)
    val ticked = BooleanArray(lines.size) { true }
    MaterialAlertDialogBuilder(this).setTitle(R.string.send_ingredients)
        .setMultiChoiceItems(lines.toTypedArray(), ticked) { _, i, on -> ticked[i] = on }
        .setPositiveButton(R.string.send) { _, _ ->
            val chosen = lines.filterIndexed { i, _ -> ticked[i] }
            if (chosen.isNotEmpty()) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Ingredients.message(chosen)).putExtra(Intent.EXTRA_SUBJECT, title)
                runCatching { startActivity(Intent.createChooser(send, getString(R.string.send_ingredients))) }
                    .onFailure { say(R.string.no_app) }
            }
        }
        .setNegativeButton(io.github.vipemee.pond.R.string.pond_cancel, null)
        .show()
}
