package io.github.vipemee.lilypad

import android.content.Context
import android.content.SharedPreferences
import io.github.vipemee.lilypad.core.Paths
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
    LOG_MAX_KB("log_max_kb", R.string.set_log_max, 200, 20, 2000);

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

    fun setFolder(context: Context, folder: String) = prefs(context).edit().putString("folder", folder).apply()

    fun keep(context: Context): Keep = runCatching { Keep.valueOf(prefs(context).getString("keep", "")!!) }.getOrDefault(Keep.WIFI)
    fun setKeep(context: Context, keep: Keep) = prefs(context).edit().putString("keep", keep.name).apply()
}

/** What the phone alone remembers about the notes: forgotten with the copy of them. */
class Marks(context: Context) {
    private val prefs = context.getSharedPreferences("marks", Context.MODE_PRIVATE)

    var compact: Boolean
        get() = prefs.getBoolean("compact", false)
        set(value) = prefs.edit().putBoolean("compact", value).apply()

    val pins: Set<String> get() = prefs.getStringSet("pins", emptySet())!!.toSet()

    fun pin(path: String, pinned: Boolean) =
        prefs.edit().putStringSet("pins", if (pinned) pins + path else pins - path).apply()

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
