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
    UNDO_STEPS("undo_steps", R.string.set_undo_steps, 200, 10, 2000);

    fun get(context: Context): Int = prefs(context).getInt(key, default).coerceIn(min, max)
    fun set(context: Context, value: Int) = prefs(context).edit().putInt(key, value.coerceIn(min, max)).apply()
}

/** When pictures and attachments are copied for reading without a network. */
enum class Keep { ALL, WIFI, OPENED }

fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

object Prefs {
    /** The test copy by default, until the app has proven itself. */
    const val DEFAULT_FOLDER = "Notes-test"
    const val ROOT = "LilyPad"

    fun folder(context: Context): String = prefs(context).getString("folder", DEFAULT_FOLDER)!!

    /** The folder name as kept, or null when it cannot be used. */
    fun cleanFolder(typed: String): String? {
        val path = typed.trim().trim('/')
        val parts = path.split('/')
        return path.takeIf { Confinement.folderName(path) && parts.none { Paths.isHidden(it) } && !parts.first().equals(ROOT, ignoreCase = true) }
    }

    /** Another folder is read-only again. */
    fun setFolder(context: Context, folder: String) =
        prefs(context).edit().putString("folder", folder).remove("allow_write").apply()

    /**
     * Whether the app may change the notes folder: the test folder, or one the user turned writing on for and
     * confirmed. The permission is for that folder only.
     */
    fun writable(context: Context): Boolean =
        folder(context).let { it == DEFAULT_FOLDER || prefs(context).getString("allow_write", null) == it }

    fun allowWrite(context: Context, allow: Boolean) = prefs(context).edit().run {
        if (allow) putString("allow_write", folder(context)) else remove("allow_write")
        apply()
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
