package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.Ingredients
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.print.PdfFile
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Note
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Servings
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.color
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.input
import io.github.vipemee.pond.ui.label
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.DecimalFormatSymbols
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import io.github.vipemee.pond.R as PondR

/** The rendered note. It is only read: nothing on this screen changes a file. */
class ReadActivity : AppCompatActivity() {
    private lateinit var path: String
    /** Only the page knows it: a link written in a note cannot tick a box. */
    private val token = java.util.UUID.randomUUID().toString()
    private lateinit var web: WebView
    private lateinit var page: ReaderPage
    private lateinit var findBar: LinearLayout
    private lateinit var findField: EditText
    private lateinit var position: TextView
    private lateinit var servingsBar: LinearLayout
    private lateinit var servingsText: TextView
    private var loaded = false
    /** A recipe shown for [to] people instead of [from]; 0: as it is written. Never saved in the note. */
    private var from = 0
    private var to = 0
    /** Web images fetched, by address: the PDF has them too. */
    private val webImages = LinkedHashMap<String, String>()
    /** The page the PDF is made from, out of sight. */
    private var printer: WebView? = null
    /** The note as shown. */
    internal var shown: Opened? = null
    private val onChange: () -> Unit = { refresh() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        path = intent.getStringExtra(PATH).orEmpty()
        if (!library.isFile(path)) return finish()
        page = ReaderPage(applicationContext, library, Paths.parent(path))
        marks.opened(path, System.currentTimeMillis())

        findField = input(getString(R.string.find_hint), "", InputType.TYPE_CLASS_TEXT)
        position = label("", muted = true, size = 13f).apply { setPadding(dp(8), 0, dp(8), 0) }
        fun LinearLayout.small(text: String, description: Int, action: () -> Unit) {
            val button = button(text, outlined = true, onClick = action)
            button.contentDescription = getString(description)
            button.minWidth = 0
            button.minimumWidth = 0
            button.setPadding(0, 0, 0, 0)
            addView(button, LinearLayout.LayoutParams(dp(48), -2))
        }
        findBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(color(PondR.color.hm_surface))
            addView(findField, LinearLayout.LayoutParams(0, -2, 1f))
            addView(position)
            small("\u2191", R.string.previous) { web.evaluateJavascript("LilyPad.step(-1)", null) }
            small("\u2193", R.string.next) { web.evaluateJavascript("LilyPad.step(1)", null) }
            small("\u2715", R.string.close) { closeFind() }
            visibility = View.GONE
        }
        from = savedInstanceState?.getInt(FROM) ?: 0
        to = savedInstanceState?.getInt(TO) ?: 0
        servingsText = label("", size = 14f)
        servingsBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
            setBackgroundColor(color(PondR.color.hm_surface))
            addView(servingsText, LinearLayout.LayoutParams(0, -2, 1f))
            small("\u2212", R.string.servings_less) { adapt(from, to - 1) }
            small("+", R.string.servings_more) { adapt(from, to + 1) }
            small("\u2715", R.string.servings_original) { adapt(0, 0) }
            visibility = View.GONE
        }
        findField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) {
                if (!findField.hasFocus()) return
                val words = JSONArray().put(s.toString())
                web.evaluateJavascript("LilyPad.find($words, false); LilyPad.step(1)", null)
            }
        })

        web = WebView(this)
        web.setBackgroundColor(color(PondR.color.hm_background)) // until the page is there, and around it
        secure(web.settings)
        web.webViewClient = client
        web.webChromeClient = object : WebChromeClient() {
            // The page puts the position of the match there: it has no other way to tell the app.
            override fun onReceivedTitle(view: WebView, title: String?) {
                if (title != null && title.matches(Regex("\\d+/\\d+"))) position.text = title
            }
        }
        frame(
            Paths.title(path), true,
            findBar to LinearLayout.LayoutParams(-1, -2),
            servingsBar to LinearLayout.LayoutParams(-1, -2),
            web to LinearLayout.LayoutParams(-1, 0, 1f),
        ).setNavigationOnClickListener { finish() }
        web.loadUrl(ReaderPage.URL)
    }

    /** JavaScript for the app's own scripts only (the page's policy); no access to files, none to the app. */
    private fun secure(settings: WebSettings) {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.setGeolocationEnabled(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.textZoom = (resources.configuration.fontScale * 100).toInt()
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
    }

    private val client = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = page.respond(request.url)

        // The view never leaves its page: a link is opened by the app.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            open(request.url)
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (url != ReaderPage.URL || loaded) return
            loaded = true
            val words = intent.getStringArrayExtra(WORDS)?.toList().orEmpty()
            if (words.isNotEmpty()) findBar.visibility = View.VISIBLE
            renderNote(words)
        }
    }

    /** Draws again when the text changed, by a sync or in the editor. */
    private fun refresh() {
        if (!loaded) return
        // Deleted or renamed elsewhere.
        if (!library.isFile(path)) return finish()
        val now = library.open(path)
        val before = shown
        if (now != null && before != null && now.data.contentEquals(before.data)) shown = now
        else if (now != null) renderNote(emptyList())
    }

    private fun renderNote(words: List<String>) {
        shown = library.open(path)
        val adapted = isAdapted()
        servingsBar.visibility = if (from > 0 && isRecipe()) View.VISIBLE else View.GONE
        servingsText.text = getString(R.string.servings_shown, to, from)
        // Nothing is written from a recipe shown with other quantities, its boxes neither.
        web.evaluateJavascript("LilyPad.render(${pageData(words, tick = library.writable && shown != null && !adapted)})", null)
    }

    private fun isRecipe() = shown?.let { Ingredients.isRecipe(String(it.data)) } == true

    /** Shown for another number of people than it is written for. */
    private fun isAdapted() = from > 0 && from != to && isRecipe()

    /** The note as it is on the screen: what is sent, too. */
    internal fun text(): String? {
        val text = shown?.let { String(it.data) } ?: return null
        val comma = DecimalFormatSymbols.getInstance(resources.configuration.locales[0]).decimalSeparator == ','
        return if (isAdapted()) Servings.adapt(text, from, to, comma) else text
    }

    /** 0 and 0: back to the recipe as it is written. */
    internal fun adapt(from: Int, to: Int) {
        if (from > 0 && to !in 1..MAX_SERVINGS) return
        this.from = from
        this.to = to
        renderNote(emptyList())
    }

    private fun pageData(words: List<String>, tick: Boolean = false, print: Boolean = false): JSONObject {
        val text = text()
        val body = text?.let { Note.parse(it).body } ?: getString(R.string.not_downloaded)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return JSONObject()
            .put("body", body)
            .put("dark", dark && !print)
            .put("print", print)
            .put("words", JSONArray(words))
            .put("tick", if (tick) token else "")
            .put("labels", JSONObject().put("broken", getString(R.string.missing_file)).put("web", getString(R.string.show_web_image)))
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) {
            library.listen(onChange)
            refresh()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(FROM, from)
        outState.putInt(TO, to)
    }

    override fun onPause() {
        library.unlisten(onChange)
        super.onPause()
    }

    override fun onDestroy() {
        closePrinter()
        if (::web.isInitialized) {
            (web.parent as? LinearLayout)?.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }

    // ── links ─────────────────────────────────────────────────────────────

    /** A link tapped in the page. */
    internal fun open(url: Uri) {
        if (url.host != ReaderPage.HOST) return external(url)
        when (url.path) {
            "/tick" -> tick(url)
            "/link" -> {
                val wiki = url.getQueryParameter("w")
                val link = url.getQueryParameter("h")
                if (wiki != null) {
                    show(page.resolveWiki(wiki), wiki)
                } else if (link != null) {
                    if (Paths.isExternal(link) || link.startsWith("//")) external(Uri.parse(if (link.startsWith("//")) "https:$link" else link))
                    else show(page.resolve(link), Paths.percentDecode(link))
                }
            }
            "/webimage" -> url.getQueryParameter("u")?.let { webImage(it) }
        }
    }

    private fun tick(url: Uri) {
        if (url.getQueryParameter("k") != token) return
        val before = shown ?: return
        val line = url.getQueryParameter("l")?.toIntOrNull() ?: return
        val after = library.tick(path, before, line, url.getQueryParameter("c") == "1")
        if (after == null) return renderNote(emptyList())
        // The box already shows it: the page is not drawn again.
        shown = library.open(path) ?: after
        send()
    }

    private fun show(target: String?, name: String) {
        when {
            target == null -> toast(getString(R.string.missing_file) + ": " + name)
            Paths.isNote(target) -> startActivity(intent(this, target))
            else -> attachment(target)
        }
    }

    /** Asked first: the address of a link can differ from its text. */
    private fun external(url: Uri) {
        if (url.scheme?.lowercase() !in listOf("http", "https", "mailto")) return toast(getString(R.string.link_refused))
        MaterialAlertDialogBuilder(this).setTitle(R.string.open_link).setMessage(url.toString())
            .setPositiveButton(R.string.open) { _, _ -> start(Intent(Intent.ACTION_VIEW, url)) }
            .setNegativeButton(PondR.string.pond_cancel, null).show()
    }

    private fun start(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast(getString(R.string.no_app)) }
    }

    private fun attachment(target: String) {
        toast(getString(PondR.string.pond_working))
        thread {
            val copy = runCatching {
                library.fetch(target)?.let { source ->
                    val dir = File(cacheDir, "open").apply { mkdirs() }
                    source.copyTo(File(dir, Paths.name(target)), overwrite = true)
                }
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (copy == null) return@runOnUiThread toast(getString(R.string.not_downloaded))
                val uri = FileProvider.getUriForFile(this, "$packageName.files", copy)
                start(Intent(Intent.ACTION_VIEW).setDataAndType(uri, ReaderPage.type(target)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
    }

    /** Fetched because the user asked: without the account, and only an image over HTTPS. */
    private fun webImage(address: String) {
        val secure = if (address.startsWith("//")) "https:$address" else address
        if (!secure.startsWith("https://", ignoreCase = true)) return toast(getString(R.string.web_image_http))
        val max = Setting.MAX_FILE_MB.get(this) * 1024L * 1024
        val timeout = Setting.HTTP_TIMEOUT_S.get(this).toLong()
        thread {
            val result = runCatching {
                val client = OkHttpClient.Builder().followSslRedirects(false).callTimeout(timeout, TimeUnit.SECONDS).build()
                client.newCall(Request.Builder().url(secure).build()).execute().use { response ->
                    val type = response.body?.contentType()
                    if (!response.isSuccessful || type?.type != "image") throw IOException("not an image")
                    val source = response.body!!.source()
                    if (source.request(max + 1)) throw IOException("too large")
                    "${type.type}/${type.subtype}" to source.readByteArray()
                }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { (type, data) ->
                    val key = Integer.toHexString(address.hashCode())
                    page.add(key, type, data)
                    webImages[address] = key
                    web.evaluateJavascript("LilyPad.webImage(${JSONObject.quote(address)}, '$key')", null)
                }.onFailure { toast(getString(R.string.web_image_failed)) }
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    // ── sending ───────────────────────────────────────────────────────────

    private fun askServings() {
        val text = shown?.let { String(it.data) } ?: return toast(getString(R.string.not_downloaded))
        askServings(if (from > 0) from else Servings.of(text), if (from > 0) to else null) { a, b -> adapt(a, b) }
    }

    private fun sendNote() {
        if (shown == null) return toast(getString(R.string.not_downloaded))
        val kinds = arrayOf(getString(R.string.send_pdf), getString(R.string.send_markdown))
        MaterialAlertDialogBuilder(this).setTitle(R.string.send_note).setItems(kinds) { _, i -> if (i == 0) sendPdf() else sendMarkdown() }
            .setNegativeButton(PondR.string.pond_cancel, null).show()
    }

    /** The file as it is, unless the recipe is shown with other quantities. */
    private fun sendMarkdown() {
        val data = if (isAdapted()) text()?.toByteArray() else shown?.data
        runCatching { fileToSend(path, "md").apply { writeBytes(data ?: throw IOException("no text")) } }
            .onSuccess { sendFile(it, "text/markdown") }
            .onFailure { failed(it) }
    }

    private fun failed(error: Throwable) {
        AppLog.error("send", error)
        toast(getString(R.string.send_failed))
    }

    /** From a page of its own, on white and unfolded; what is on the screen stays as it is. */
    private fun sendPdf() {
        closePrinter()
        val paper = WebView(this)
        printer = paper
        secure(paper.settings)
        paper.settings.textZoom = 100
        paper.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // It has a size, which the diagrams need, but is out of the screen.
        paper.translationX = OUT_OF_SIGHT
        addContentView(paper, ViewGroup.LayoutParams(-1, -1))
        val waiting = MaterialAlertDialogBuilder(this).setTitle(R.string.send_note).setMessage(PondR.string.pond_working)
            .setNegativeButton(PondR.string.pond_cancel) { _, _ -> closePrinter() }.setOnCancelListener { closePrinter() }.create()
        waiting.setCanceledOnTouchOutside(false)
        waiting.show()
        fun check() {
            if (printer !== paper) return
            paper.evaluateJavascript("LilyPad.isReady()") { ready ->
                if (printer !== paper) return@evaluateJavascript
                if (ready == "true") writePdf(paper) { waiting.dismiss() } else paper.postDelayed({ check() }, CHECK_MS)
            }
        }
        val data = pageData(emptyList(), print = true)
        paper.webViewClient = object : WebViewClient() {
            private var started = false
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = page.respond(request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onPageFinished(view: WebView, url: String?) {
                if (url != ReaderPage.URL || started) return
                started = true
                paper.evaluateJavascript("LilyPad.render($data)", null)
                for ((address, key) in webImages) paper.evaluateJavascript("LilyPad.webImage(${JSONObject.quote(address)}, '$key')", null)
                check()
            }
        }
        paper.loadUrl(ReaderPage.URL)
    }

    private fun writePdf(paper: WebView, ended: () -> Unit) {
        val title = Paths.title(path)
        val attributes = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
            .setMinMargins(PrintAttributes.Margins(MARGIN, MARGIN, MARGIN, MARGIN)).build()
        val file = fileToSend(path, "pdf")
        PdfFile.write(paper.createPrintDocumentAdapter(title), attributes, file) { error ->
            if (isDestroyed) return@write
            ended()
            if (printer !== paper) return@write
            if (error == null) {
                closePrinter()
                return@write sendFile(file, "application/pdf")
            }
            // Android's own print screen can still save it as a PDF; it reads the page, closed with this screen.
            AppLog.error("pdf", error)
            runCatching { getSystemService(PrintManager::class.java).print(title, paper.createPrintDocumentAdapter(title), attributes) }
                .onFailure { failed(it) }
        }
    }

    private fun closePrinter() {
        val paper = printer ?: return
        printer = null
        (paper.parent as? ViewGroup)?.removeView(paper)
        // Not from within one of its own calls.
        Handler(Looper.getMainLooper()).post { paper.destroy() }
    }

    // ── menu ──────────────────────────────────────────────────────────────

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        fun shown(id: Int, title: Int, icon: Int) = menu.add(Menu.NONE, id, Menu.NONE, title).apply {
            setIcon(icon)
            this.icon?.setTint(color(PondR.color.hm_on_topbar))
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        shown(FIND, R.string.find_in_note, R.drawable.ic_search)
        shown(OUTLINE, R.string.outline, R.drawable.ic_outline)
        shown(EDIT, R.string.edit, R.drawable.ic_edit)
        menu.add(Menu.NONE, RENAME, Menu.NONE, R.string.rename)
        menu.add(Menu.NONE, DELETE, Menu.NONE, R.string.delete)
        menu.add(Menu.NONE, VERSIONS, Menu.NONE, R.string.versions)
        menu.add(Menu.NONE, SERVINGS, Menu.NONE, R.string.servings)
        menu.add(Menu.NONE, INGREDIENTS, Menu.NONE, R.string.send_ingredients)
        menu.add(Menu.NONE, SEND, Menu.NONE, R.string.send_note)
        menu.add(Menu.NONE, FOLD, Menu.NONE, R.string.fold_all)
        menu.add(Menu.NONE, UNFOLD, Menu.NONE, R.string.unfold_all)
        menu.add(Menu.NONE, PIN, Menu.NONE, R.string.pin).setCheckable(true).isChecked = path in marks.pins
        return true
    }

    /** Also called each time the menu opens: the note may have become a recipe, or no longer be one. */
    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val recipe = Ingredients.isRecipe(library.text(path).orEmpty())
        menu.findItem(INGREDIENTS)?.isVisible = recipe
        menu.findItem(SERVINGS)?.isVisible = recipe
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            FIND -> {
                findBar.visibility = View.VISIBLE
                findField.requestFocus()
                getSystemService(InputMethodManager::class.java).showSoftInput(findField, 0)
            }
            OUTLINE -> outline()
            FOLD -> web.evaluateJavascript("LilyPad.foldAll(true)", null)
            UNFOLD -> web.evaluateJavascript("LilyPad.foldAll(false)", null)
            EDIT -> if (mayWrite()) startActivity(EditActivity.intent(this, path))
            RENAME -> renameNote(path) { reopen(it) }
            DELETE -> deleteNote(path) { finish() }
            INGREDIENTS -> sendIngredients(Ingredients.of(text().orEmpty()), Paths.name(path).substringBeforeLast('.'))
            SERVINGS -> askServings()
            SEND -> sendNote()
            VERSIONS -> startActivity(ListActivity.intent(this, ListActivity.What.VERSIONS, path))
            PIN -> {
                marks.pin(path, path !in marks.pins)
                item.isChecked = path in marks.pins
                send()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun reopen(to: String) {
        startActivity(intent(this, to))
        finish()
    }

    private fun closeFind() {
        findBar.visibility = View.GONE
        findField.clearFocus()
        findField.setText("")
        position.text = ""
        web.evaluateJavascript("LilyPad.clearFind()", null)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(findField.windowToken, 0)
    }

    private fun outline() {
        web.evaluateJavascript("LilyPad.outline()") { answer ->
            val headings = runCatching { JSONArray(answer) }.getOrNull()
            if (headings == null || headings.length() == 0) {
                toast(getString(R.string.no_heading))
                return@evaluateJavascript
            }
            val names = Array(headings.length()) { i ->
                headings.getJSONObject(i).let { "\u2003".repeat(it.getInt("level") - 1) + it.getString("text") }
            }
            MaterialAlertDialogBuilder(this).setTitle(R.string.outline)
                .setItems(names) { _, i -> web.evaluateJavascript("LilyPad.goHeading($i)", null) }.show()
        }
    }

    companion object {
        const val PATH = "path"
        const val WORDS = "words"
        private const val INGREDIENTS = 11
        private const val SERVINGS = 12
        private const val SEND = 13
        private const val FROM = "from"
        private const val TO = "to"
        private const val OUT_OF_SIGHT = 100_000f
        /** Thousandths of an inch: 15 mm. */
        private const val MARGIN = 590
        private const val CHECK_MS = 100L
        private const val FIND = 1
        private const val OUTLINE = 2
        private const val FOLD = 3
        private const val UNFOLD = 4
        private const val PIN = 5
        private const val EDIT = 6
        private const val RENAME = 7
        private const val DELETE = 9
        private const val VERSIONS = 10

        fun intent(context: Context, path: String, words: List<String> = emptyList()): Intent =
            Intent(context, ReadActivity::class.java).putExtra(PATH, path).putExtra(WORDS, words.toTypedArray())
    }
}
