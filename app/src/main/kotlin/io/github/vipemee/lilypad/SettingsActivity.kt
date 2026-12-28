package io.github.vipemee.lilypad

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.LoginActivity
import io.github.vipemee.pond.ui.Page
import io.github.vipemee.pond.ui.ask
import io.github.vipemee.pond.ui.card
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.padded
import io.github.vipemee.pond.R as PondR

class SettingsActivity : AppCompatActivity() {
    private lateinit var page: Page
    private var advanced = false

    private val createLog = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { target ->
            runCatching { contentResolver.openOutputStream(target, "wt")!!.use { it.write(AppLog.text().toByteArray()) } }
                .onSuccess { toast(getString(R.string.saved)) }
                .onFailure { toast(getString(PondR.string.pond_error, it.message.orEmpty())) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        advanced = savedInstanceState?.getBoolean(ADVANCED) ?: false
        page = Page(this, getString(R.string.settings), back = true)
        page.onPull = { done -> library.sync(library.fullDue) { done() } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ADVANCED, advanced)
    }

    /** Also back from the sign-in. */
    override fun onResume() {
        super.onResume()
        render()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun keepName(keep: Keep) = getString(
        when (keep) {
            Keep.ALL -> R.string.keep_all
            Keep.WIFI -> R.string.keep_wifi
            Keep.OPENED -> R.string.keep_opened
        },
    )

    private fun render() {
        page.clear()
        page.button(getString(R.string.tour_name), outlined = true) { startActivity(Intent(this, TourActivity::class.java)) }

        page.heading(getString(R.string.account))
        val account = pond.account
        if (account == null) {
            page.note(getString(R.string.signed_out_text))
            page.button(getString(PondR.string.pond_sign_in)) { LoginActivity.ask(this) }
        } else {
            page.note(getString(PondR.string.pond_signed_in_as, account.login))
            page.button(getString(PondR.string.pond_sign_out), outlined = true) {
                confirm(getString(R.string.sign_out_text), getString(PondR.string.pond_sign_out)) {
                    pond.signOut { revoked -> if (!revoked) toast(getString(R.string.not_revoked)) }
                    render()
                }
            }
        }

        page.heading(getString(R.string.notes_folder))
        page.add(
            card(Prefs.folder(this), getString(R.string.notes_folder_explain), onClick = {
                ask(getString(R.string.notes_folder), Prefs.DEFAULT_FOLDER, Prefs.folder(this), InputType.TYPE_CLASS_TEXT) { typed ->
                    val folder = Prefs.cleanFolder(typed)
                    if (folder == null) {
                        toast(getString(R.string.folder_invalid))
                    } else if (folder != Prefs.folder(this) && library.journal?.isEmpty == false) {
                        MaterialAlertDialogBuilder(this).setTitle(R.string.notes_folder).setMessage(R.string.folder_unsent)
                            .setPositiveButton(PondR.string.pond_ok, null).show()
                        app.syncAll()
                    } else {
                        library.changeFolder(folder)
                        app.syncAll()
                        render()
                    }
                }
            }),
        )

        page.heading(getString(R.string.writing))
        val folder = Prefs.folder(this)
        if (Prefs.writable(this)) {
            page.add(card(getString(R.string.writing_on, folder), getString(R.string.writing_turn_off), onClick = {
                Prefs.allowWrite(this, false)
                render()
            }))
        } else {
            page.add(card(getString(R.string.writing_off, folder), getString(R.string.writing_turn_on), onClick = {
                confirm(getString(R.string.writing_confirm, folder), getString(R.string.writing_allow)) {
                    Prefs.allowWrite(this, true)
                    library.sync(full = true)
                    render()
                }
            }))
        }

        page.heading(getString(R.string.images))
        page.add(
            card(keepName(Prefs.keep(this)), getString(R.string.images_explain), onClick = {
                MaterialAlertDialogBuilder(this).setTitle(R.string.images)
                    .setSingleChoiceItems(Keep.entries.map { keepName(it) }.toTypedArray(), Prefs.keep(this).ordinal) { dialog, i ->
                        Prefs.setKeep(this, Keep.entries[i])
                        dialog.dismiss()
                        library.sync()
                        render()
                    }.show()
            }),
        )

        page.button(getString(if (advanced) R.string.set_advanced_hide else R.string.set_advanced_show), outlined = true) {
            advanced = !advanced
            render()
        }
        if (advanced) advanced()
        page.note(getString(R.string.about, BuildConfig.VERSION_NAME))
    }

    private fun advanced() {
        page.heading(getString(R.string.journal))
        page.note(getString(R.string.journal_explain))
        page.button(getString(R.string.journal_save)) { createLog.launch(AppLog.fileName()) }
        page.button(getString(R.string.journal_clear), outlined = true) {
            AppLog.clear()
            toast(getString(R.string.journal_cleared))
        }

        page.heading(getString(R.string.settings))
        for (s in Setting.entries) {
            page.add(
                card(getString(s.label), s.get(this).toString(), onClick = {
                    ask(getString(s.label), "${s.min} – ${s.max}", s.get(this).toString(), InputType.TYPE_CLASS_NUMBER) { text ->
                        text.toIntOrNull()?.let {
                            s.set(this, it)
                            if (s == Setting.EXCERPT_LINES || s == Setting.INDEX_MAX_KB) library.rebuild()
                            render()
                        }
                    }
                }),
            )
        }

        page.button(getString(R.string.licences), outlined = true) { licences() }
    }

    private fun licences() {
        val text = assets.list(LICENCES).orEmpty().sorted().joinToString("\n\n\n") { name ->
            name.removeSuffix(".txt") + "\n\n" + assets.open("$LICENCES/$name").bufferedReader().use { it.readText() }
        }
        MaterialAlertDialogBuilder(this).setTitle(R.string.licences)
            .setView(ScrollView(this).apply { addView(padded(label(text, size = 12f))) })
            .setPositiveButton(PondR.string.pond_ok, null).show()
    }

    private companion object {
        const val LICENCES = "reader/vendor/licenses"
        const val ADVANCED = "advanced"
    }
}
