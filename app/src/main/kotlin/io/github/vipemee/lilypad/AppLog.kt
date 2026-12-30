package io.github.vipemee.lilypad

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The diagnostic journal, kept in the app's private storage and leaving the phone only when the user saves
 * it. It never receives names of notes or folders, their content, passwords, keys or account names.
 */
object AppLog {
    private var context: Context? = null

    fun init(context: Context) {
        this.context = context
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            error("crash", e)
            previous?.uncaughtException(thread, e)
        }
    }

    private fun file() = context?.let { File(it.filesDir, "log.txt") }

    @Synchronized
    fun write(tag: String, message: String) {
        Log.w(tag, message)
        val file = file() ?: return
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        runCatching {
            file.appendText("$time $tag: $message\n")
            val max = Setting.LOG_MAX_KB.get(context!!) * 1024L
            if (file.length() > max) file.writeText(file.readText().let { it.substring(it.length / 2).substringAfter('\n') })
        }
    }

    private val last = HashMap<String, String>()

    /** For what is said again at each sync: written only when [message] differs from the last one like it. */
    @Synchronized
    fun state(message: String) {
        if (last.put(message.substringBefore(':'), message) != message) write("state", message)
    }

    private val SAFE = Regex("[A-Za-z -]+: HTTP \\d{3}|HTTP \\d{3}|refused: [A-Z]+|file too large|cancelled")

    /** The class of the error and where it happened; its message only when it cannot name anything. */
    fun error(where: String, e: Throwable) {
        val frames = e.stackTrace.filter { "vipemee" in it.className }.take(5)
            .joinToString("") { "\n    at ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        val message = e.message?.takeIf { SAFE.matches(it) }?.let { ": $it" }.orEmpty()
        write(where, "${e.javaClass.simpleName}$message$frames")
    }

    /** pond-kit's lines about requests carry file paths: only the method and the answer are kept. */
    fun http(line: String) {
        val method = line.substringBefore(' ')
        val code = line.substringAfterLast("-> ", "")
        if (code.isNotEmpty()) write("http", "$method -> $code")
    }

    @Synchronized
    fun text(): String {
        val header = "LilyPad Notes ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n"
        return header + (file()?.takeIf { it.exists() }?.readText().orEmpty())
    }

    @Synchronized
    fun clear() {
        last.clear()
        file()?.delete()
    }

    fun fileName() = "lilypad-log-" + Build.MODEL.replace(Regex("[^A-Za-z0-9]+"), "-") + ".txt"
}
