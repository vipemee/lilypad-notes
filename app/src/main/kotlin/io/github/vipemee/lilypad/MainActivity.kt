package io.github.vipemee.lilypad

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.LruCache
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.vipemee.lilypad.core.Card
import io.github.vipemee.lilypad.core.Names
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Photos
import io.github.vipemee.lilypad.core.Sort
import io.github.vipemee.lilypad.core.Sorting
import io.github.vipemee.pond.GroupView
import io.github.vipemee.pond.R as PondR
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.GroupsActivity
import io.github.vipemee.pond.ui.LoginActivity
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.color
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.label
import java.io.File
import java.util.concurrent.Executors

/** The dark top bar above [content], clear of the system bars and the keyboard. */
fun AppCompatActivity.frame(title: String, back: Boolean, vararg content: Pair<View, LinearLayout.LayoutParams>): Toolbar {
    val bar = Toolbar(this)
    bar.setBackgroundColor(color(PondR.color.hm_topbar))
    bar.setTitleTextColor(color(PondR.color.hm_on_topbar))
    setSupportActionBar(bar)
    supportActionBar?.title = title
    supportActionBar?.setDisplayHomeAsUpEnabled(back)
    bar.navigationIcon?.setTint(color(PondR.color.hm_on_topbar))
    bar.overflowIcon?.mutate()?.setTint(color(PondR.color.hm_on_topbar))
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    root.addView(bar, LinearLayout.LayoutParams(-1, -2))
    content.forEach { (view, params) -> root.addView(view, params) }
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
        v.setPadding(i.left, i.top, i.right, i.bottom)
        WindowInsetsCompat.CONSUMED
    }
    setContentView(root)
    return bar
}

fun Context.cardBackground() = GradientDrawable().apply {
    setColor(color(PondR.color.hm_surface))
    setStroke(dp(1), color(PondR.color.hm_outline))
    cornerRadius = dp(10).toFloat()
}

/** A list of views built as they scroll into sight. */
class Rows : RecyclerView.Adapter<Rows.Holder>() {
    class Holder(val frame: ViewGroup) : RecyclerView.ViewHolder(frame)

    var rows: List<() -> View> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(-1, -2)
            setPadding(context.dp(12), context.dp(4), context.dp(12), context.dp(4))
        },
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.frame.removeAllViews()
        holder.frame.addView(rows[position](), LinearLayout.LayoutParams(-1, -2))
    }
}

/** The notes screen: breadcrumb, folders first, then cards. */
class MainActivity : AppCompatActivity() {
    private var folder = ""
    private lateinit var crumbs: LinearLayout
    private lateinit var crumbsScroll: HorizontalScrollView
    private lateinit var status: TextView
    private lateinit var bar: Toolbar
    private var conflicts = 0
    private lateinit var accountSign: ImageView
    private lateinit var groupSign: ImageView
    private lateinit var puller: SwipeRefreshLayout
    internal val adapter = Rows()
    private val onChange: () -> Unit = { render() }
    private val onPond: () -> Unit = { render() }
    /** The count of the removals already asked about, so that one question is not repeated at each change. */
    private var asked = 0

    private val images = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val decoder = Executors.newSingleThreadExecutor()

    private val up = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = open(Paths.parent(folder))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folder = savedInstanceState?.getString(FOLDER).orEmpty()
        crumbs = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
        }
        crumbsScroll = HorizontalScrollView(this).apply { addView(crumbs) }
        status = label("", muted = true, size = 13f).apply { setPadding(dp(16), dp(4), dp(16), dp(4)) }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@MainActivity.adapter
        }
        // Pulling down is the only way to sync by hand: a screen reader is given it as an action.
        ViewCompat.addAccessibilityAction(status, getString(R.string.sync_now)) { _, _ ->
            app.syncAll(library.fullDue)
            true
        }
        puller = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(color(PondR.color.hm_primary))
            addView(list, ViewGroup.LayoutParams(-1, -1))
            setOnRefreshListener { if (pond.account == null) isRefreshing = false else app.syncAll(library.fullDue) { isRefreshing = false } }
        }
        val signs = LinearLayout(this)
        signs.background = InsetDrawable(ContextCompat.getDrawable(this, R.drawable.status_chip_background), 0, dp(4), 0, dp(4))
        signs.setPadding(dp(10), 0, dp(10), 0) // after the background, which brings its own
        accountSign = statusIcon(signs)
        groupSign = statusIcon(signs)
        // Under the bar rather than in it: there is room whatever the size of the text.
        val signsRow = FrameLayout(this).apply { addView(signs, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL)) }
        bar = frame(
            getString(R.string.app_name), false,
            signsRow to LinearLayout.LayoutParams(-1, -2),
            crumbsScroll to LinearLayout.LayoutParams(-1, -2),
            status to LinearLayout.LayoutParams(-1, -2),
            puller to LinearLayout.LayoutParams(-1, 0, 1f),
        )
        onBackPressedDispatcher.addCallback(this, up)
        if (savedInstanceState == null && !TourActivity.shown(this)) startActivity(Intent(this, TourActivity::class.java))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(FOLDER, folder)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        with(Prefs) {
            if (movedNotice) {
                movedNotice = false
                MaterialAlertDialogBuilder(this@MainActivity).setTitle(R.string.notes_folder).setMessage(R.string.folder_moved)
                    .setPositiveButton(PondR.string.pond_ok, null).show()
            }
        }
        library.listen(onChange)
        pond.listen(onPond)
        if (pond.account != null) {
            library.accountChanged()
            val every = Setting.AUTO_SYNC_MIN.get(this)
            val age = System.currentTimeMillis() - library.syncedAt
            val due = library.syncedAt == 0L || age >= every * 60_000L
            if (!library.syncing && (due || library.journal?.isEmpty == false)) app.syncAll()
        }
        render()
    }

    override fun onPause() {
        library.unlisten(onChange)
        pond.unlisten(onPond)
        puller.isRefreshing = false
        super.onPause()
    }

    override fun onDestroy() {
        decoder.shutdownNow()
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        fun add(id: Int, title: Int, icon: Int) = menu.add(Menu.NONE, id, Menu.NONE, title).apply {
            setIcon(icon)
            this.icon?.setTint(color(PondR.color.hm_on_topbar))
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        add(NEW, R.string.add_new, R.drawable.ic_add)
        add(SEARCH, R.string.search, R.drawable.ic_search)
        add(SORT, R.string.sort, R.drawable.ic_sort)
        menu.add(Menu.NONE, TOUR, Menu.NONE, R.string.tour_name)
        menu.add(Menu.NONE, CONFLICTS, Menu.NONE, R.string.conflicts)
        menu.add(Menu.NONE, GROUPS, Menu.NONE, PondR.string.pond_groups)
        menu.add(Menu.NONE, TRASH, Menu.NONE, R.string.trash)
        menu.add(Menu.NONE, COMPACT, Menu.NONE, R.string.compact).setCheckable(true).isChecked = marks.compact
        menu.add(Menu.NONE, DEVICE, Menu.NONE, R.string.device_title)
        menu.add(Menu.NONE, SETTINGS, Menu.NONE, R.string.settings)
        menu.add(Menu.NONE, ABOUT, Menu.NONE, R.string.menu_about)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(CONFLICTS).apply {
            isVisible = conflicts > 0
            title = SpannableString(getString(R.string.conflicts_count, conflicts)).apply {
                setSpan(ForegroundColorSpan(color(PondR.color.hm_error)), 0, length, 0)
                setSpan(StyleSpan(Typeface.BOLD), 0, length, 0)
            }
        }
        return super.onPrepareOptionsMenu(menu)
    }

    /** "Conflicts" is in the menu only when there are some; the colour of the three dots then says so. */
    private fun showConflicts(count: Int) {
        conflicts = count
        bar.overflowIcon?.mutate()?.setTint(if (count > 0) getColor(R.color.conflict_dots) else color(PondR.color.hm_on_topbar))
        invalidateOptionsMenu()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            NEW -> addNew(folder)
            TOUR -> startActivity(Intent(this, TourActivity::class.java))
            ABOUT -> about()
            GROUPS -> startActivity(Intent(this, GroupsActivity::class.java))
            CONFLICTS -> startActivity(ListActivity.intent(this, ListActivity.What.CONFLICTS))
            TRASH -> startActivity(ListActivity.intent(this, ListActivity.What.TRASH))
            SEARCH -> startActivity(Intent(this, SearchActivity::class.java))
            SORT -> chooseSort()
            COMPACT -> {
                marks.compact = !marks.compact
                item.isChecked = marks.compact
                render()
            }
            DEVICE -> startActivity(Intent(this, AssociatedDeviceActivity::class.java))
            SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun chooseSort() {
        val names = arrayOf(getString(R.string.sort_modified), getString(R.string.sort_title), getString(R.string.sort_created), getString(R.string.sort_opened))
        MaterialAlertDialogBuilder(this).setTitle(R.string.sort)
            .setSingleChoiceItems(names, marks.sort(folder).ordinal) { dialog, i ->
                marks.sort(folder, Sort.entries[i])
                dialog.dismiss()
                render()
            }.show()
    }

    private fun open(path: String) {
        folder = path
        render()
    }

    /** Account and group, as in HopMap and FrogTick: a blue dot when it is so, a struck grey one when not. A tap says it in words. */
    private fun statusIcon(row: LinearLayout) = ImageView(this).also {
        it.setColorFilter(Color.WHITE)
        row.addView(it, LinearLayout.LayoutParams(dp(34), dp(42))) // the sign is small, the place to tap is not
    }

    private fun showStatus(view: ImageView, ok: Boolean, icon: Int, on: Int, off: Int, tell: () -> String) {
        val sign = ContextCompat.getDrawable(this, icon)!!
        view.setImageDrawable(if (ok) sign else LayerDrawable(arrayOf(sign, ContextCompat.getDrawable(this, R.drawable.ic_strike)!!)))
        view.background = InsetDrawable(ContextCompat.getDrawable(this, if (ok) R.drawable.status_dot_ok else R.drawable.status_dot_off), dp(6), dp(10), dp(6), dp(10))
        view.setPadding(dp(9), dp(13), dp(9), dp(13)) // after the background, which brings its own
        view.alpha = if (ok) 1f else 0.75f
        view.contentDescription = getString(if (ok) on else off)
        view.setOnClickListener { Toast.makeText(this, tell(), Toast.LENGTH_LONG).show() }
    }

    private fun updateStatusIcons() {
        val account = pond.account
        showStatus(accountSign, account != null, R.drawable.ic_person, R.string.status_account, R.string.status_account_off) {
            if (account == null) getString(R.string.status_tip_account_off) else getString(R.string.status_tip_account_on, account.login)
        }
        val joined = pond.views.filter { it.joined }
        showStatus(groupSign, joined.isNotEmpty(), R.drawable.ic_group, R.string.status_group, R.string.status_group_off) {
            when {
                joined.isNotEmpty() -> getString(R.string.status_tip_group_on, joined.joinToString { it.name })
                pond.views.isNotEmpty() -> getString(R.string.status_tip_group_waiting)
                else -> getString(R.string.status_tip_group_off)
            }
        }
    }

    private fun render() {
        updateStatusIcons()
        val signedIn = pond.account != null
        // A folder removed by a sync, or another account: back to what is there.
        while (folder.isNotEmpty() && library.items[folder]?.isFolder != true) folder = Paths.parent(folder)
        up.isEnabled = folder.isNotEmpty()
        renderCrumbs()
        showConflicts(if (signedIn) library.conflicts().size else 0)

        val notes = if (signedIn) library.index.notes(folder) else emptyList()
        val folders = if (signedIn) library.folders(folder).sortedWith(compareBy(Sorting.TITLES) { Paths.name(it.first) }) else emptyList()
        val waiting = library.journal?.pending ?: 0
        val unnoted = signedIn && runCatching { app.locks }.getOrNull()?.let { !it.isEmpty && !it.noted } == true
        val message = if (!signedIn) "" else listOfNotNull(
            if (library.syncing) {
                library.progress?.let { getString(R.string.syncing_count, it.first, it.second) } ?: getString(R.string.syncing)
            } else {
                library.problem
            },
            library.sharing?.let { getString(R.string.share_progress, it.first, it.second) },
            getString(R.string.share_incomplete, library.shareFailed).takeIf { library.shareFailed > 0 && library.sharing == null },
            getString(R.string.not_sent_count, waiting).takeIf { waiting > 0 && !library.syncing },
            getString(R.string.read_only_folder).takeIf { !library.writable },
            getString(R.string.recovery_reminder).takeIf { unnoted },
        ).joinToString("\n")
        status.text = message
        status.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
        status.setOnClickListener { if (library.stopped > 0) askRemovals() else if (unnoted) showRecoveryKey() }
        if (library.stopped == 0) asked = 0 else if (library.stopped != asked && !library.syncing) askRemovals()

        val shared = sharedGroups()
        val rows = ArrayList<() -> View>()
        if (!signedIn) {
            rows.add { label(getString(R.string.signed_out_text)) }
            rows.add { button(getString(PondR.string.pond_sign_in)) { LoginActivity.ask(this) } }
            rows.add { button(getString(R.string.tour_name), outlined = true) { startActivity(Intent(this, TourActivity::class.java)) } }
        } else {
            folders.forEach { (path, count) -> rows.add { folderRow(path, count, groupOf(path, shared)) } }
            val opened = marks.opened()
            val pins = marks.pins
            val byPath = notes.associateBy { it.path }
            Sorting.sort(notes.map { Card(it.path, it.title, it.modified, it.created, opened[it.path] ?: 0) }, marks.sort(folder), pins)
                .forEach { card -> rows.add { noteRow(byPath.getValue(card.path), card.path in pins, groupOf(card.path, shared)) } }
            if (notes.isEmpty() && folders.isEmpty() && !library.syncing) {
                rows.add { label(getString(if (folder.isEmpty()) R.string.empty_root else R.string.empty_folder, Prefs.folder(this)), muted = true) }
                if (folder.isEmpty()) rows.add { button(getString(R.string.change_folder), outlined = true) { startActivity(Intent(this, SettingsActivity::class.java)) } }
            }
        }
        adapter.rows = rows
    }

    /** A sync stopped before removing many notes: only the user knows whether that was meant. */
    private fun askRemovals() {
        asked = library.stopped
        MaterialAlertDialogBuilder(this).setTitle(R.string.removals_title)
            .setMessage(getString(R.string.removals_text, library.stopped))
            .setPositiveButton(R.string.removals_go) { _, _ -> library.sync(full = true, remove = true) { app.syncAll() } }
            .setNegativeButton(R.string.removals_wait, null).show()
    }

    private fun renderCrumbs() {
        crumbs.removeAllViews()
        crumbsScroll.visibility = if (folder.isEmpty()) View.GONE else View.VISIBLE
        if (folder.isEmpty()) return
        val parts = folder.split('/')
        val path = listOf("") + parts.indices.map { parts.take(it + 1).joinToString("/") }
        path.forEachIndexed { i, p ->
            if (i > 0) crumbs.addView(label("\u203A", muted = true))
            val name = if (p.isEmpty()) Prefs.folder(this) else Paths.name(p)
            crumbs.addView(
                label(name, muted = i == path.lastIndex).apply {
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    if (i < path.lastIndex) {
                        setTextColor(color(PondR.color.hm_primary))
                        setOnClickListener { open(p) }
                    }
                },
            )
        }
        crumbsScroll.post { crumbsScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun folderRow(path: String, notes: Int, shared: GroupView?): View = LinearLayout(this).apply {
        val away = library.isAway(path)
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = cardBackground()
        addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_folder)
                setColorFilter(color(PondR.color.hm_primary))
            },
            LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) },
        )
        addView(label(Paths.name(path)), LinearLayout.LayoutParams(0, -2, 1f))
        if (away || Paths.parent(path).isEmpty() && library.isLocked(path)) {
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_lock)
                    setColorFilter(color(PondR.color.hm_primary))
                    contentDescription = getString(if (away) R.string.locked_away else R.string.locked_mark)
                },
                LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) },
            )
        }
        if (shared != null) addView(sharedMark(shared, R.string.shared_mark_folder), LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
        if (!away) addView(label(notes.toString(), muted = true, size = 13f))
        setOnClickListener { if (away) enterRecoveryKey() else open(path) }
        if (!away) setOnLongClickListener {
            val choices = listOfNotNull<Pair<Int, () -> Unit>>(
                R.string.rename to { renameFolder(path) },
                R.string.move_to to { moveFolder(path) },
                lockChoice(path),
                R.string.delete to { deleteFolder(path) },
            )
            MaterialAlertDialogBuilder(context).setTitle(Paths.name(path))
                .setItems(choices.map { getString(it.first) }.toTypedArray()) { _, i -> choices[i].second() }.show()
            true
        }
    }

    private fun noteRow(note: NoteRow, pinned: Boolean, shared: GroupView?): View = LinearLayout(this).apply {
        val compact = marks.compact
        orientation = LinearLayout.HORIZONTAL
        minimumHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = cardBackground()
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(
            label(note.title).apply {
                setTypeface(typeface, Typeface.BOLD)
                if (pinned) {
                    setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_pin, 0, 0, 0)
                    compoundDrawablePadding = dp(6)
                    compoundDrawablesRelative[0]?.mutate()?.setTint(color(PondR.color.hm_primary))
                    contentDescription = getString(R.string.pinned_note, note.title)
                }
            },
        )
        if (!compact) {
            val excerpt = SpannableStringBuilder()
            // The first line often repeats the title.
            note.excerpt.dropWhile { it.heading && it.text.equals(note.title, ignoreCase = true) }.forEach { line ->
                if (excerpt.isNotEmpty()) excerpt.append('\n')
                val from = excerpt.length
                excerpt.append(line.text)
                if (line.heading) excerpt.setSpan(StyleSpan(Typeface.BOLD), from, excerpt.length, 0)
            }
            if (excerpt.isNotEmpty()) {
                texts.addView(
                    label(excerpt, muted = true, size = 13f).apply {
                        maxLines = Setting.EXCERPT_LINES.get(context)
                        ellipsize = TextUtils.TruncateAt.END
                    },
                )
            }
        }
        val date = DateUtils.formatDateTime(
            context, if (marks.sort(folder) == Sort.CREATED) note.created else note.modified,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
        )
        val state = listOfNotNull(
            date,
            getString(R.string.not_sent).takeIf { library.unsent(note.path) },
            getString(R.string.conflict).takeIf { Names.isConflict(note.path) },
        ).joinToString(" \u2013 ")
        val stateLine = label(state, muted = true, size = 12f)
        texts.addView(if (shared != null) marked(stateLine, shared, R.string.shared_mark_note) else stateLine)
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (!compact) thumbnail(note)?.let { addView(it, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginStart = dp(8) }) }
        setOnClickListener { startActivity(ReadActivity.intent(context, note.path)) }
        setOnLongClickListener {
            val choices = listOf<Pair<Int, () -> Unit>>(
                (if (pinned) R.string.unpin else R.string.pin) to {
                    marks.pin(note.path, !pinned)
                    render()
                    send()
                },
                R.string.rename to { renameNote(note.path) {} },
                R.string.move_to to { moveNote(note.path) {} },
                R.string.delete to { deleteNote(note.path) {} },
            )
            MaterialAlertDialogBuilder(context).setTitle(note.title)
                .setItems(choices.map { getString(it.first) }.toTypedArray()) { _, i -> choices[i].second() }.show()
            true
        }
    }

    /** From the copy on the phone only: a list asks nothing from the network. */
    private fun thumbnail(note: NoteRow): ImageView? {
        val link = note.image ?: return null
        val folder = Paths.parent(note.path)
        val path = Paths.candidates(folder, link).firstOrNull { library.isFile(it) }
            ?: Paths.wiki(folder, link, library.files()) ?: return null
        val file = library.stored(path) ?: return null
        val view = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val key = "${file.path} ${file.lastModified()}"
        images.get(key)?.let {
            view.setImageBitmap(it)
            return view
        }
        val size = dp(64)
        decoder.execute {
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
                turned(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }), file)
            }.getOrNull() ?: return@execute
            images.put(key, bitmap)
            view.post { view.setImageBitmap(bitmap) }
        }
        return view
    }

    /** As the photo says it is to be seen: decoding alone leaves it lying on its side. */
    private fun turned(bitmap: Bitmap, file: File): Bitmap {
        val start = ByteArray(256 * 1024)
        val read = file.inputStream().use { it.read(start) }
        val turn = Matrix()
        when (Photos.orientation(start.copyOf(maxOf(read, 0)))) {
            2 -> turn.setScale(-1f, 1f)
            3 -> turn.setRotate(180f)
            4 -> turn.setScale(1f, -1f)
            5 -> turn.apply { setRotate(90f); postScale(-1f, 1f) }
            6 -> turn.setRotate(90f)
            7 -> turn.apply { setRotate(-90f); postScale(-1f, 1f) }
            8 -> turn.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
    }

    private companion object {
        const val FOLDER = "folder"
        const val SEARCH = 1
        const val SORT = 2
        const val COMPACT = 3
        const val SETTINGS = 5
        const val NEW = 6
        const val GROUPS = 8
        const val CONFLICTS = 9
        const val TRASH = 10
        const val TOUR = 11
        const val ABOUT = 12
        const val DEVICE = 13
    }
}
