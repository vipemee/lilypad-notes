package io.github.vipemee.lilypad

import android.content.Context
import android.content.SharedPreferences
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Pins
import io.github.vipemee.lilypad.core.Sort
import io.github.vipemee.pond.Confinement
import org.json.JSONObject

/** Every number the app goes by is a setting. */
enum class Setting(val key: String, val label: Int, val default: Int, val min: Int, val max: Int) {
    AUTO_SYNC_MIN("auto_sync_min", R.string.set_auto_sync, 15, 0, 1440),
    SYNC_BACKGROUND_MIN("sync_background_min", R.string.set_sync_background, 30, 15, 1440),
    JOIN_SCREEN_S("join_screen_s", R.string.set_join_screen, 10, 5, 600),
    JOIN_CLOSED_S("join_closed_s", R.string.set_join_closed, 60, 30, 3600),
    MAX_FILE_MB("max_file_mb", R.string.set_max_file, 25, 1, 100),
    EXCERPT_LINES("excerpt_lines", R.string.set_excerpt, 4, 1, 12),
    SEARCH_FEW("search_few", R.string.set_search_few, 5, 0, 1000),
    SEARCH_MAX("search_max", R.string.set_search_max, 100, 10, 1000),
    INDEX_MAX_KB("index_max_kb", R.string.set_index_max, 500, 50, 900),
    HTTP_TIMEOUT_S("http_timeout_s", R.string.set_http_timeout, 30, 5, 300),
    LOGIN_POLL_S("login_poll_s", R.string.set_login_poll, 2, 1, 30),
    LOGIN_ATTEMPTS("login_attempts", R.string.set_login_attempts, 300, 10, 2000),
    LOG_MAX_KB("log_max_kb", R.string.set_log_max, 200, 20, 2000),
    AUTOSAVE_S("autosave_s", R.string.set_autosave, 2, 1, 60),
    VERSIONS_KEPT("versions_kept", R.string.set_versions_kept, 10, 1, 100),
    VERSIONS_DAYS("versions_days", R.string.set_versions_days, 30, 1, 365),
    REMOVE_PERCENT("remove_percent", R.string.set_remove_percent, 20, 1, 100),
    HIGHLIGHT_MAX_KB("highlight_max_kb", R.string.set_highlight_max, 100, 0, 2000),
    UNDO_STEPS("undo_steps", R.string.set_undo_steps, 200, 10, 2000),
    PARALLEL("parallel_requests", R.string.set_parallel, 4, 1, 8),
    FULL_CHECK_HOURS("full_check_hours", R.string.set_full_check, 24, 0, 720);

    fun get(context: Context): Int = prefs(context).getInt(key, default).coerceIn(min, max)
    fun set(context: Context, value: Int) = prefs(context).edit().putInt(key, value.coerceIn(min, max)).apply()
}

/** When pictures and attachments are copied for reading without a network. */
enum class Keep { ALL, WIFI, OPENED }

fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

object Prefs {
    /** Where the other note apps of a Murena account keep theirs. */
    const val DEFAULT_FOLDER = "Notes"
    /** The default up to beta7. */
    const val OLD_DEFAULT = "Notes-test"
    const val ROOT = "LilyPad"

    fun folder(context: Context): String = prefs(context).getString("folder", DEFAULT_FOLDER)!!

    /** The folder name as kept, or null when it cannot be used. */
    fun cleanFolder(typed: String): String? {
        val path = typed.trim().trim('/')
        val parts = path.split('/')
        return path.takeIf { Confinement.folderName(path) && parts.none { Paths.isHidden(it) } && !parts.first().equals(ROOT, ignoreCase = true) }
    }

    /** Another folder is read-only again, and the default one writable again. The choice is then the user's. */
    fun setFolder(context: Context, folder: String) =
        prefs(context).edit().putString("folder", folder).remove("allow_write").remove("no_write").remove("moving").apply()

    /**
     * Whether the app may change the notes folder: the default one unless the user made it read-only, or one
     * the user turned writing on for and confirmed. The permission is for that folder only.
     */
    fun writable(context: Context): Boolean = folder(context).let {
        if (it == DEFAULT_FOLDER) prefs(context).getString("no_write", null) != it
        else prefs(context).getString("allow_write", null) == it
    }

    fun allowWrite(context: Context, allow: Boolean) = prefs(context).edit().run {
        val folder = folder(context)
        if (folder == DEFAULT_FOLDER) {
            if (allow) remove("no_write") else putString("no_write", folder)
        } else {
            if (allow) putString("allow_write", folder) else remove("allow_write")
        }
        apply()
    }

    // ── from the former default (beta7 and before) ───────────────────────

    /**
     * Once, at the first start of beta8. A folder that was chosen is kept (the former default stays writable
     * when it was chosen). A phone that only had the former default, with a copy of it, is to move: [copyOf]
     * is the folder of the copy on the phone.
     */
    fun upgrade(context: Context, copyOf: String?) {
        if (prefs(context).getBoolean("beta8", false)) return
        prefs(context).edit().putBoolean("beta8", true).apply()
        if (!prefs(context).contains("folder")) {
            if (copyOf == OLD_DEFAULT) stayForNow(context)
        } else if (folder(context) == OLD_DEFAULT) {
            allowWrite(context, true)
        }
    }

    /** Whether nothing says which folder the user wants. */
    fun neverChosen(context: Context) = !prefs(context).contains("folder")

    /** The former default stays in use, writable, until nothing is left to send there. */
    fun stayForNow(context: Context) = prefs(context).edit()
        .putString("folder", OLD_DEFAULT).putString("allow_write", OLD_DEFAULT).putBoolean("moving", true).apply()

    fun moving(context: Context) = prefs(context).getBoolean("moving", false)

    /** The user named the folder in use: it stays. */
    fun stay(context: Context) = prefs(context).edit().remove("moving").apply()

    /** To tell once that the folder is now the default one. */
    var Context.movedNotice: Boolean
        get() = prefs(this).getBoolean("moved_notice", false)
        set(value) = prefs(this).edit().putBoolean("moved_notice", value).apply()

    /** Former notes folders that shared folders are copied from: they may be read. */
    fun former(context: Context): Set<String> = prefs(context).getStringSet("former", null).orEmpty()
    fun addFormer(context: Context, folder: String) {
        if (folder !in former(context)) prefs(context).edit().putStringSet("former", former(context) + folder).apply()
    }

    fun keep(context: Context): Keep = runCatching { Keep.valueOf(prefs(context).getString("keep", "")!!) }.getOrDefault(Keep.WIFI)
    fun setKeep(context: Context, keep: Keep) = prefs(context).edit().putString("keep", keep.name).apply()
}

/** What the phone alone remembers about the notes: forgotten with the copy of them. */
class Marks(private val context: Context) {
    private val prefs = context.getSharedPreferences("marks", Context.MODE_PRIVATE)

    var compact: Boolean
        get() = prefs.getBoolean("compact", false)
        set(value) = prefs.edit().putBoolean("compact", value).apply()

    /** The pins of every notes folder, as last agreed with `LilyPad/state.json`. */
    var allPins: Pins
        @Synchronized get() = Pins(prefs.getString("pins2", null)).also { pins ->
            // Those of the first beta, which stayed on the phone.
            prefs.getStringSet("pins", null)?.let { old ->
                old.forEach { pins.set(folder(), it, true, 1) }
                prefs.edit().putString("pins2", pins.toJson()).remove("pins").apply()
            }
        }
        @Synchronized set(value) = prefs.edit().putString("pins2", value.toJson()).apply()

    private fun folder() = Prefs.folder(context)

    val pins: Set<String> get() = allPins.pinned(folder())

    @Synchronized fun pin(path: String, pinned: Boolean) {
        allPins = allPins.apply { set(folder(), path, pinned, System.currentTimeMillis()) }
    }

    @Synchronized fun movePin(from: String, to: String) {
        allPins = allPins.apply { move(folder(), from, to, System.currentTimeMillis()) }
    }

    private fun json(name: String) = JSONObject(prefs.getString(name, "{}")!!)

    private fun put(name: String, key: String, value: Any) = prefs.edit().putString(name, json(name).put(key, value).toString()).apply()

    fun opened(): Map<String, Long> = json("opened").let { o -> o.keys().asSequence().associateWith { o.getLong(it) } }
    fun opened(path: String, at: Long) = put("opened", path, at)

    fun sort(folder: String): Sort = runCatching { Sort.valueOf(json("sort").getString(folder)) }.getOrDefault(Sort.MODIFIED)
    fun sort(folder: String, sort: Sort) = put("sort", folder, sort.name)

    fun clear() {
        val compact = compact
        prefs.edit().clear().putBoolean("compact", compact).apply()
    }
}
