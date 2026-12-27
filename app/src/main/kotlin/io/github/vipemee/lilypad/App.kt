package io.github.vipemee.lilypad

import android.app.Application
import android.content.Context
import io.github.vipemee.pond.Cloud
import io.github.vipemee.pond.Confinement
import io.github.vipemee.pond.FileStorage
import io.github.vipemee.pond.GroupView
import io.github.vipemee.pond.LoginFlow
import io.github.vipemee.pond.MurenaCloud
import io.github.vipemee.pond.Pond
import io.github.vipemee.pond.PondHost
import io.github.vipemee.pond.PondOwner
import io.github.vipemee.pond.PondStorage

const val KEY_ALIAS = "lilypad-files"

open class App : Application(), PondOwner {
    lateinit var host: Host
        private set
    lateinit var library: Library
        private set
    lateinit var marks: Marks
        private set

    override val pond: Pond get() = host.pond

    protected open fun makeHost(): Host = Host(this)

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        marks = Marks(this)
        host = makeHost()
        library = Library(this)
    }
}

val Context.app: App get() = applicationContext as App
val Context.library: Library get() = app.library
val Context.marks: Marks get() = app.marks

/** How the app plugs into the account of pond-kit. */
open class Host(private val context: Context, storage: PondStorage? = null) : PondHost() {
    override val rootFolder get() = Prefs.ROOT
    override val linkScheme get() = "lilypad"
    override val userAgent get() = "LilyPad/0.1 (Android)"
    override val storage: PondStorage = storage ?: FileStorage(context, KEY_ALIAS)
    override val httpTimeoutMs get() = Setting.HTTP_TIMEOUT_S.get(context) * 1000L
    override val loginPollMs get() = Setting.LOGIN_POLL_S.get(context) * 1000L
    override val loginAttempts get() = Setting.LOGIN_ATTEMPTS.get(context)

    /** The notes folder, read-only unless writing is allowed there. */
    override val otherFolders get() = listOf(Confinement.Folder(Prefs.folder(context), Prefs.writable(context)))

    val pond by lazy { Pond(this) }

    override fun connect(account: LoginFlow.Account, guard: Confinement): Cloud = MurenaCloud(
        account.server, account.login, account.appPassword, guard, { httpTimeoutMs }, userAgent,
        Guard.client(
            Guard(Prefs.ROOT, { Prefs.folder(context).takeIf { Prefs.writable(context) } }, { Setting.MAX_FILE_MB.get(context) * 1024L * 1024 }),
        ),
    )

    override fun log(tag: String, message: String) {
        if (tag == "http") AppLog.http(message) else if (tag != "state") AppLog.write(tag, message)
    }

    override fun failed(where: String, e: Throwable) = AppLog.error(where, e)

    override fun signedIn() = context.library.accountChanged()

    /** The copy of the notes goes with the account. */
    override fun signedOut(groups: List<GroupView>) = context.library.wipe()
}
