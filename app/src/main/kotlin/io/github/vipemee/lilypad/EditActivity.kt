package io.github.vipemee.lilypad

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Editing
import io.github.vipemee.lilypad.core.History
import io.github.vipemee.lilypad.core.Journal
import io.github.vipemee.lilypad.core.Ingredients
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Photos
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.color
import io.github.vipemee.pond.ui.dp
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import io.github.vipemee.lilypad.core.Editable as NoteText
import io.github.vipemee.pond.R as PondR

/** The source of a note, with a toolbar, undo and redo. What is typed is saved by itself. */
class EditActivity : AppCompatActivity() {
    private lateinit var path: String
    internal lateinit var field: EditText
    private lateinit var history: History
    /** The account and folder the note was opened from. */
    private var owner: Journal? = null
    private var opened: Opened? = null
    /** Turns the text of the editor back into the file, endings and all. */
    private var source: NoteText? = null
    private var applying = false
    private var changed = false
    private var camera: File? = null
    private val main = Handler(Looper.getMainLooper())
    private val autosave = Runnable { save() }
    private val highlight = Runnable { highlight() }

    private val access = CameraAccess(this, R.string.camera_refused_photo) { takePhoto() }
    private val pick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { insert(it) } }
    private val take = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = camera ?: return@registerForActivityResult
        if (taken && file.length() > 0) addImage("IMG_${stamp()}.jpg", file.readBytes())
        file.delete() // it says where it was taken
        file.delete()
        camera = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        path = intent.getStringExtra(PATH).orEmpty()
        savedInstanceState?.getString(CAMERA)?.let { camera = File(it) }
        owner = library.journal
        val open = library.open(path)
        val text = open?.let { NoteText.decode(it.data) }
        if (open == null || text == null || !library.writable) {
            say(if (open == null) R.string.not_downloaded else if (text == null) R.string.not_text else R.string.read_only)
            return finish()
        }
        opened = open
        source = NoteText(text)
        history = History(Setting.UNDO_STEPS.get(this))

        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            background = null
            textSize = 16f
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setText(source!!.text)
        }
        field.addTextChangedListener(watcher)
        val bar = LinearLayout(this).apply { setPadding(dp(8), 0, dp(8), 0) }
        fun tool(text: String, description: Int, action: () -> Unit) {
            val button = button(text, outlined = true, onClick = action)
            button.contentDescription = getString(description)
            button.minWidth = 0
            button.minimumWidth = 0
            button.setPadding(dp(12), 0, dp(12), 0)
            bar.addView(button, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
        }
        tool("H", R.string.tool_heading) { act(Editing.Action.HEADING) }
        tool("B", R.string.tool_bold) { act(Editing.Action.BOLD) }
        tool("\u2022", R.string.tool_list) { act(Editing.Action.LIST) }
        tool("\u2611", R.string.tool_checkbox) { act(Editing.Action.CHECKBOX) }
        tool("\u25A6", R.string.tool_table) { act(Editing.Action.TABLE) }
        tool("</>", R.string.tool_code) { act(Editing.Action.CODE) }
        tool("\uD83D\uDD17", R.string.tool_link) { act(Editing.Action.LINK) }
        tool("\uD83D\uDDBC", R.string.tool_image) { chooseImage() }
        frame(
            Paths.title(path), true,
            field to LinearLayout.LayoutParams(-1, 0, 1f),
            HorizontalScrollView(this).apply {
                setBackgroundColor(color(PondR.color.hm_surface))
                addView(bar)
            } to LinearLayout.LayoutParams(-1, -2),
        ).setNavigationOnClickListener { finish() }
        highlight()
    }

    private val watcher = object : TextWatcher {
        private var removed = ""

        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
            removed = s.substring(start, start + count)
        }

        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
            if (!applying) history.record(start, removed, s.substring(start, start + count))
        }

        override fun afterTextChanged(s: Editable) {
            changed = true
            main.removeCallbacks(autosave)
            main.postDelayed(autosave, Setting.AUTOSAVE_S.get(this@EditActivity) * 1000L)
            main.removeCallbacks(highlight)
            main.postDelayed(highlight, 300)
            invalidateOptionsMenu()
        }
    }

    /** Writes what is in the editor to the phone; the server gets it at the next sync. */
    internal fun save() {
        main.removeCallbacks(autosave)
        val from = opened ?: return
        val text = source ?: return
        // Signed out or another folder meanwhile: the same path is another file.
        if (owner !== library.journal || !library.writable) return
        val data = text.restore(field.text.toString()).toByteArray()
        opened = library.save(path, data, from)
    }

    /** Back to the screen: a note not being changed shows what a sync brought meanwhile. */
    override fun onResume() {
        super.onResume()
        val from = opened ?: return
        val text = source ?: return
        if (owner !== library.journal || !text.restore(field.text.toString()).toByteArray().contentEquals(from.data)) return
        val now = library.open(path) ?: return
        if (now.data.contentEquals(from.data)) return
        val decoded = NoteText.decode(now.data) ?: return
        opened = now
        source = NoteText(decoded)
        applying = true
        field.setText(source!!.text)
        applying = false
        history = History(Setting.UNDO_STEPS.get(this))
        invalidateOptionsMenu()
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    override fun onStop() {
        if (changed && opened != null) send()
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        camera?.let { outState.putString(CAMERA, it.path) }
        super.onSaveInstanceState(outState)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        fun add(id: Int, title: Int, icon: Int, enabled: Boolean) = menu.add(Menu.NONE, id, Menu.NONE, title).apply {
            setIcon(icon)
            this.icon?.mutate()?.setTint(color(PondR.color.hm_on_topbar))
            this.icon?.alpha = if (enabled) 255 else 90
            isEnabled = enabled
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        if (opened == null) return false
        add(UNDO, R.string.undo, R.drawable.ic_undo, history.canUndo)
        add(REDO, R.string.redo, R.drawable.ic_redo, history.canRedo)
        menu.add(Menu.NONE, INGREDIENTS, Menu.NONE, R.string.send_ingredients)
        return true
    }

    /** Also called each time the menu opens: goes by the text as it is being written. */
    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(INGREDIENTS)?.isVisible = Ingredients.isRecipe(field.text.toString())
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            UNDO -> history.undo()?.let { replay(it) }
            REDO -> history.redo()?.let { replay(it) }
            INGREDIENTS -> ingredients()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    /** The selected lines, whole; without a selection, those under the "Ingredients" heading. */
    private fun ingredients() {
        val text = field.text.toString()
        val from = minOf(field.selectionStart, field.selectionEnd)
        val to = maxOf(field.selectionStart, field.selectionEnd)
        val lines = if (from in 0 until to) {
            val start = text.lastIndexOf('\n', from - 1) + 1
            val end = text.indexOf('\n', to - 1).let { if (it < 0) text.length else it }
            Ingredients.selected(text.substring(start, end))
        } else {
            Ingredients.of(text)
        }
        sendIngredients(lines, Paths.name(path).substringBeforeLast('.'))
    }

    private fun replay(edit: History.Edit) {
        applying = true
        field.text.replace(edit.at, edit.at + edit.length, edit.text)
        field.setSelection(edit.at + edit.text.length)
        applying = false
        invalidateOptionsMenu()
    }

    /** Puts [new] in the editor, replacing only what differs, so that undo and the view stay where they are. */
    private fun replace(new: String) {
        val old = field.text.toString()
        var head = 0
        while (head < old.length && head < new.length && old[head] == new[head]) head++
        var tail = 0
        while (tail < old.length - head && tail < new.length - head && old[old.length - 1 - tail] == new[new.length - 1 - tail]) tail++
        field.text.replace(head, old.length - tail, new.substring(head, new.length - tail))
    }

    internal fun act(action: Editing.Action) {
        val a = minOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val b = maxOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val result = Editing.apply(field.text.toString(), a, b, action)
        replace(result.text)
        field.setSelection(result.start, result.end)
    }

    // ── pictures ──────────────────────────────────────────────────────────

    internal fun chooseImage() {
        val choices = arrayOf(getString(R.string.image_gallery), getString(R.string.image_camera))
        MaterialAlertDialogBuilder(this).setTitle(R.string.tool_image).setItems(choices) { _, i ->
            runCatching {
                if (i == 0) pick.launch("image/*") else access.use()
            }.onFailure { say(R.string.no_app) }
        }.show()
    }

    private fun takePhoto() {
        runCatching {
            val file = File(cacheDir, "open/camera.jpg").apply { parentFile!!.mkdirs(); delete() }
            camera = file
            take.launch(FileProvider.getUriForFile(this, "$packageName.files", file))
        }.onFailure { say(R.string.no_app) }
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun insert(uri: Uri) {
        val max = Setting.MAX_FILE_MB.get(this) * 1024L * 1024
        val data = runCatching {
            contentResolver.openInputStream(uri)!!.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(65536)
                while (out.size() <= max) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return say(R.string.image_failed)
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        val type = contentResolver.getType(uri)?.substringAfter('/')?.replace("jpeg", "jpg") ?: "jpg"
        addImage(name?.takeIf { '.' in it } ?: "IMG_${stamp()}.$type", data)
    }

    internal fun addImage(name: String, data: ByteArray) {
        if (owner !== library.journal || !library.writable) return
        // Checked first: a picture cut at the limit must not pass once lightened.
        if (data.size > Setting.MAX_FILE_MB.get(this) * 1024L * 1024) return say(R.string.image_failed)
        val (kept, content) = withoutPlace(name, data) ?: return say(R.string.image_failed)
        val link = library.addImage(Paths.parent(path), kept, content) ?: return say(R.string.image_failed)
        val at = maxOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val line = "![]($link)"
        field.text.insert(at, line)
        field.setSelection(at + line.length)
        save()
    }

    /**
     * The picture without the data saying where and when it was taken, and its name. A format that cannot be
     * cleaned (HEIC) becomes a JPEG; null when that cannot be done either, and the picture is not inserted.
     */
    private fun withoutPlace(name: String, data: ByteArray): Pair<String, ByteArray>? {
        Photos.clean(data)?.let { return name to it }
        if (Photos.kind(data) != Photos.Kind.OTHER) return null // damaged
        val jpeg = runCatching {
            val bitmap = if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
            } else {
                BitmapFactory.decodeByteArray(data, 0, data.size)!!
            }
            ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) }.toByteArray()
        }.getOrNull() ?: return null
        val cleaned = Photos.clean(jpeg) ?: return null
        return "${name.substringBeforeLast('.')}.jpg" to cleaned
    }

    // ── highlighting ──────────────────────────────────────────────────────

    private fun highlight() {
        val text = field.text
        text.getSpans(0, text.length, Mark::class.java).forEach { text.removeSpan(it.span) ; text.removeSpan(it) }
        if (text.length > Setting.HIGHLIGHT_MAX_KB.get(this) * 1024) return
        val primary = color(PondR.color.hm_primary)
        fun mark(range: IntRange, span: Any) {
            text.setSpan(span, range.first, range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(Mark(span), range.first, range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for ((pattern, style) in STYLES) {
            for (found in pattern.findAll(text)) {
                mark(
                    found.range,
                    when (style) {
                        Style.HEADING -> ForegroundColorSpan(primary).also { mark(found.range, StyleSpan(Typeface.BOLD)) }
                        Style.BOLD -> StyleSpan(Typeface.BOLD)
                        Style.CODE -> TypefaceSpan("monospace")
                        Style.LINK -> ForegroundColorSpan(primary)
                    },
                )
            }
        }
    }

    /** Tells the spans of the highlighting from those of the keyboard. */
    private class Mark(val span: Any)

    private enum class Style { HEADING, BOLD, CODE, LINK }

    companion object {
        private const val PATH = "path"
        private const val CAMERA = "camera"
        private const val INGREDIENTS = 3
        private const val UNDO = 1
        private const val REDO = 2

        private val STYLES = listOf(
            Regex("(?m)^#{1,6} .*$") to Style.HEADING,
            Regex("\\*\\*[^*\\n]+\\*\\*") to Style.BOLD,
            Regex("(?m)^```[\\s\\S]*?^```|`[^`\\n]+`") to Style.CODE,
            Regex("!?\\[[^\\]\\n]*]\\([^)\\n]*\\)|\\[\\[[^\\]\\n]+]]|(?m)^\\s*(?:[-*+]|\\d+[.)])(?: \\[[ xX]])? ") to Style.LINK,
        )

        fun intent(context: Context, path: String): Intent = Intent(context, EditActivity::class.java).putExtra(PATH, path)
    }
}
