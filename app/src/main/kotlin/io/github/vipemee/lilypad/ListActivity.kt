package io.github.vipemee.lilypad

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Names
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Versions
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.padded
import io.github.vipemee.pond.R as PondR

/** The conflict copies, the trash of the server, or the previous versions of one note. */
class ListActivity : AppCompatActivity() {
    enum class What { CONFLICTS, TRASH, VERSIONS }

    private lateinit var what: What
    private lateinit var path: String
    internal val adapter = Rows()
    private var trashed: List<Trashed>? = null
    private var failed = false
    private val onChange: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        what = What.valueOf(intent.getStringExtra(WHAT) ?: What.CONFLICTS.name)
        path = intent.getStringExtra(PATH).orEmpty()
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@ListActivity.adapter
        }
        frame(
            when (what) {
                What.CONFLICTS -> getString(R.string.conflicts)
                What.TRASH -> getString(R.string.trash)
                What.VERSIONS -> getString(R.string.versions)
            },
            true,
            list to LinearLayout.LayoutParams(-1, 0, 1f),
        ).setNavigationOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        library.listen(onChange)
        if (what == What.TRASH) load()
        render()
    }

    override fun onPause() {
        library.unlisten(onChange)
        super.onPause()
    }

    private fun load() {
        library.trash { result ->
            failed = result.isFailure
            trashed = result.getOrNull() ?: emptyList()
            render()
        }
    }

    private fun render() {
        val rows = ArrayList<() -> View>()
        when (what) {
            What.CONFLICTS -> {
                rows.add { label(getString(R.string.conflicts_explain), muted = true, size = 13f) }
                val copies = library.conflicts()
                if (copies.isEmpty()) rows.add { label(getString(R.string.nothing_here), muted = true) }
                copies.forEach { copy -> rows.add { row(Paths.title(copy), Paths.parent(copy)) { conflict(copy) } } }
            }
            What.TRASH -> {
                rows.add { label(getString(R.string.trash_explain), muted = true, size = 13f) }
                val files = trashed
                if (files == null) rows.add { label(getString(R.string.loading), muted = true) }
                else if (failed) rows.add { label(getString(R.string.sync_offline), muted = true) }
                else if (files.isEmpty()) rows.add { label(getString(R.string.nothing_here), muted = true) }
                files.orEmpty().forEach { file ->
                    rows.add { row(Paths.name(file.original), Paths.parent(file.original) + " \u2013 " + date(file.deleted)) { restore(file) } }
                }
            }
            What.VERSIONS -> {
                rows.add { label(getString(R.string.versions_explain), muted = true, size = 13f) }
                val versions = library.versions.list(path)
                if (versions.isEmpty()) rows.add { label(getString(R.string.nothing_here), muted = true) }
                versions.forEach { v -> rows.add { row(date(v.time), Paths.title(path)) { version(v) } } }
            }
        }
        adapter.rows = rows
    }

    private fun date(time: Long) =
        DateUtils.formatDateTime(this, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)

    private fun row(title: String, detail: String, tapped: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        minimumHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = cardBackground()
        addView(label(title).apply { setTypeface(typeface, Typeface.BOLD) })
        if (detail.isNotEmpty()) addView(label(detail, muted = true, size = 12f))
        setOnClickListener { tapped() }
    }

    private fun conflict(copy: String) {
        val original = Names.original(copy).takeIf { library.isFile(it) }
        val choices = listOfNotNull(
            getString(R.string.open_copy) to { startActivity(ReadActivity.intent(this, copy)) },
            original?.let { getString(R.string.open_original) to { startActivity(ReadActivity.intent(this, it)) } },
            original?.let { getString(R.string.keep_copy) to { keepCopy(copy, it) } },
            getString(if (original != null) R.string.keep_original else R.string.delete_copy) to { deleteNote(copy) { render() } },
        )
        MaterialAlertDialogBuilder(this).setTitle(Paths.title(copy))
            .setItems(choices.map { it.first }.toTypedArray()) { _, i -> choices[i].second() }.show()
    }

    private fun keepCopy(copy: String, original: String) {
        if (!mayWrite()) return
        confirm(getString(R.string.keep_copy_text, Paths.title(original)), getString(R.string.keep)) {
            if (library.keepCopy(copy, original)) send() else say(R.string.not_downloaded)
            render()
        }
    }

    private fun restore(file: Trashed) {
        if (!library.restorable(file)) {
            say(R.string.restore_refused)
            return
        }
        confirm(getString(R.string.restore_text, Paths.name(file.original)), getString(R.string.restore)) {
            library.restore(file) { result ->
                say(if (result.isSuccess) R.string.restored else R.string.sync_offline)
                load()
            }
        }
    }

    private fun version(v: Versions.Version) {
        val data = runCatching { v.file.readBytes() }.getOrNull() ?: return
        val dialog = MaterialAlertDialogBuilder(this).setTitle(date(v.time))
            .setView(ScrollView(this).apply { addView(padded(label(String(data), size = 13f))) })
            .setNegativeButton(R.string.close, null)
        if (library.writable) {
            dialog.setPositiveButton(R.string.restore) { _, _ ->
                val opened = library.open(path)
                if (opened == null) {
                    say(R.string.not_downloaded)
                } else {
                    library.save(path, data, opened)
                    send()
                    finish()
                }
            }
        }
        dialog.show()
    }

    companion object {
        private const val WHAT = "what"
        private const val PATH = "path"

        fun intent(context: Context, what: What, path: String = ""): Intent =
            Intent(context, ListActivity::class.java).putExtra(WHAT, what.name).putExtra(PATH, path)
    }
}
