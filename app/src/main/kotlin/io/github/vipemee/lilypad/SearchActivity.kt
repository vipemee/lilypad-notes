package io.github.vipemee.lilypad

import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Search
import io.github.vipemee.pond.GroupView
import io.github.vipemee.pond.ui.color
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.input
import io.github.vipemee.pond.ui.label
import java.util.concurrent.Executors

/** Results with highlighted extracts; a tap opens the note at the first match. */
class SearchActivity : AppCompatActivity() {
    private lateinit var field: EditText
    internal val adapter = Rows()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var asked = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        field = input(getString(R.string.search_hint), "", InputType.TYPE_CLASS_TEXT).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@SearchActivity.adapter
        }
        frame(
            getString(R.string.search), true,
            field to LinearLayout.LayoutParams(-1, -2),
            list to LinearLayout.LayoutParams(-1, 0, 1f),
        ).setNavigationOnClickListener { finish() }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) = search(s.toString())
        })
        field.requestFocus()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun search(query: String) {
        asked = query
        val few = Setting.SEARCH_FEW.get(this)
        val max = Setting.SEARCH_MAX.get(this)
        val index = library.index
        worker.execute {
            if (query != asked) return@execute // typed on since
            val result = runCatching { index.search(query, few, max) }
            main.post {
                if (query != asked || isDestroyed) return@post
                result.onFailure { AppLog.error("search", it) }
                show(query, result.getOrDefault(emptyList()))
            }
        }
    }

    private fun show(query: String, hits: List<Pair<Search.Hit, String>>) {
        val rows = ArrayList<() -> View>()
        if (hits.isEmpty() && Search.terms(query).isNotEmpty()) rows.add { label(getString(R.string.no_result), muted = true) }
        val shared = sharedGroups()
        hits.forEach { (hit, title) -> rows.add { row(hit, title, groupOf(hit.id, shared)) } }
        adapter.rows = rows
    }

    private fun row(hit: Search.Hit, title: String, shared: GroupView?): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = cardBackground()
        val heading = label(title).apply { setTypeface(typeface, Typeface.BOLD) }
        addView(if (shared != null) marked(heading, shared, R.string.shared_mark_note) else heading)
        val folder = Paths.parent(hit.id)
        if (folder.isNotEmpty()) addView(label(folder, muted = true, size = 12f))
        val extract = SpannableString(hit.extract)
        hit.marks.forEach { extract.setSpan(BackgroundColorSpan(color(R.color.highlight)), it.first, it.last + 1, 0) }
        if (extract.isNotEmpty()) addView(label(extract, muted = true, size = 14f))
        setOnClickListener { startActivity(ReadActivity.intent(context, hit.id, hit.words)) }
    }
}
