package io.github.vipemee.lilypad

import android.app.Activity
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
import io.github.vipemee.pond.SyncWork
import java.io.File
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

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

    /**
     * The notes, then the groups and their shared folders, then the notes again when the group brought
     * something.
     */
    fun syncAll(full: Boolean = false, done: () -> Unit = {}) {
        // Also the move from the former default, once all is sent there.
        fun end() {
            if (!library.syncing && library.complete && library.moveToDefault()) syncAll(done = done) else done()
        }
        library.sync(full) {
            pond.sync {
                if (host.sharedChanged.getAndSet(false)) {
                    library.sync { end() }
                } else {
                    end()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        marks = Marks(this)
        host = makeHost()
        library = Library(this)
        Prefs.upgrade(this, library.copyOf)
        library.moveToDefault()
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
    override val otherFolders: List<Confinement.Folder>
        get() {
            val folder = Prefs.folder(context)
            // Former folders, read-only; not one around or inside the folder in use, which would close it.
            val former = Prefs.former(context).filter { !overlap(it, folder) }.map { Confinement.Folder(it) }
            return listOf(Confinement.Folder(folder, Prefs.writable(context))) + former
        }

    val pond by lazy { Pond(this) }

    /** Set when an exchange changed files here: they are then to be sent to this account's notes folder. */
    val sharedChanged = AtomicBoolean()

    override fun syncWork(): SyncWork = ShareWork(context, sharedChanged)

    override fun groupRows(activity: Activity, group: GroupView) = sharedRows(activity, group)

    /** Just admitted: the shared folder can be read. */
    override fun joined(group: GroupView) {
        context.app.syncAll()
    }

    override fun groupGone(group: GroupView, left: Boolean) {
        File(context.filesDir, "shared/${group.id}").deleteRecursively()
    }

    override fun connect(account: LoginFlow.Account, guard: Confinement): Cloud = MurenaCloud(
        account.server, account.login, account.appPassword, guard, { httpTimeoutMs }, userAgent,
        Guard.client(
            Guard(Prefs.ROOT, { Prefs.folder(context).takeIf { Prefs.writable(context) } }, { Setting.MAX_FILE_MB.get(context) * 1024L * 1024 }),
            OkHttpClient.Builder().addInterceptor(Retry()).build(),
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
