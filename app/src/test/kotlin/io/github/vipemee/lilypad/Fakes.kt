package io.github.vipemee.lilypad

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import io.github.vipemee.pond.Cloud
import io.github.vipemee.pond.Confinement
import io.github.vipemee.pond.LoginFlow
import io.github.vipemee.pond.PondStorage
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** The synthetic notes of src/test/resources/fixture. */
val fixture: File by lazy { File(Fakes::class.java.getResource("/fixture")!!.toURI()) }

private object Fakes

private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }

/** Every file of the fixture with its content. */
fun snapshot(): Map<String, String> = fixture.walkTopDown().filter { it.isFile }
    .associate { it.relativeTo(fixture).invariantSeparatorsPath to hash(it.readBytes()) }

/**
 * A Nextcloud in memory: each account has files; a share mounts an owner's folder under its name. The app's two
 * network threads (notes, groups) use it at the same time: its collections take that, and one change is one.
 */
class Server {
    /** "owner:path" to content. */
    val files = ConcurrentSkipListMap<String, ByteArray>()
    val folders: MutableSet<String> = ConcurrentHashMap.newKeySet()
    class Share(val id: Long, val owner: String, val path: String, val with: String, val note: String) {
        /** Where the recipient has it: at the top of their files, until they move it. */
        @Volatile var mount = path.substringAfterLast('/')
    }
    val shares = CopyOnWriteArrayList<Share>()
    private val version = AtomicLong()
    private val tags = ConcurrentHashMap<String, Long>()

    /** The fixture as the folder [root] of [user]. */
    fun load(user: String, root: String) {
        folders.add("$user:$root")
        fixture.walkTopDown().filter { it != fixture }.forEach {
            val path = "$user:$root/${it.relativeTo(fixture).invariantSeparatorsPath}"
            if (it.isDirectory) folders.add(path) else set(path, it.readBytes())
        }
    }

    @Synchronized fun set(path: String, data: ByteArray) {
        tags[path] = next()
        files[path] = data
    }

    fun text(path: String) = files[path]?.let { String(it) }

    private fun under(path: String) = (files.keys + folders).filter { it == path || it.startsWith("$path/") }

    fun tag(path: String): String =
        if (path in files) "v${tags[path]}" else hash(under(path).sorted().joinToString { "$it ${tags[it]}" }.toByteArray())

    @Synchronized fun move(from: String, to: String) {
        for (p in under(from)) {
            val target = to + p.removePrefix(from)
            files.remove(p)?.let { files[target] = it }
            tags.remove(p)?.let { tags[target] = it }
            if (folders.remove(p)) folders.add(target)
        }
    }

    @Synchronized fun delete(path: String) {
        under(path).forEach {
            files.remove(it)
            folders.remove(it)
        }
    }

    fun exists(path: String) = path in files || path in folders || under(path).isNotEmpty()

    fun next() = version.incrementAndGet()
}

/**
 * The account of [user] on [server], behind the confinement the app declares. It records every change asked
 * of it.
 */
class FakeCloud(val server: Server, private val user: String) : Cloud {
    var guard: Confinement? = null
    val writes = CopyOnWriteArrayList<String>()
    val asked = CopyOnWriteArrayList<String>()
    var offline = false
    /** A failure to answer a request with, given as "method path"; counted in [asked] and [writes] all the same. */
    var trouble: ((String) -> IOException?)? = null

    private fun answer(request: String) {
        trouble?.invoke(request)?.let { throw it }
    }
    /** Paths of the account hidden from the listing, as if removed on the server. */
    val removed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun real(path: String, write: Boolean = false): String {
        if (offline) throw IOException("offline")
        guard?.check(path, write)
        val share = server.shares.firstOrNull { it.with == user && (path == it.mount || path.startsWith(it.mount + "/")) }
        return if (share == null) "$user:$path" else "${share.owner}:${share.path}${path.removePrefix(share.mount)}"
    }

    override fun list(path: String): List<Cloud.Entry> {
        val dir = real(path)
        asked.add("list $path")
        answer("list $path")
        val names = (server.files.keys + server.folders).filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/").substringBefore('/') }
        return names.distinct().sorted().filter { "$path/$it" !in removed }.map { name ->
            val child = "$dir/$name"
            Cloud.Entry(name, server.tag(child), child !in server.files, 1_700_000_000_000L + name.length * 1000L)
        }
    }

    override fun get(path: String): ByteArray {
        val at = real(path)
        asked.add("get $path")
        answer("get $path")
        return server.files[at] ?: throw Cloud.NotFound("not found")
    }

    private fun parentThere(at: String) {
        val parent = at.substringBeforeLast('/', "")
        if (parent.isNotEmpty() && !server.exists(parent)) throw Cloud.NotFound("no such folder")
    }

    override fun put(path: String, data: ByteArray) {
        val at = real(path, true)
        writes.add("put $path")
        answer("put $path")
        parentThere(at)
        server.set(at, data)
    }

    override fun putIf(path: String, data: ByteArray, tag: String?): String {
        val at = real(path, true)
        writes.add("put $path")
        answer("put $path")
        synchronized(server) {
            parentThere(at)
            if (if (tag == null) at in server.files else at !in server.files || server.tag(at) != tag) throw Cloud.Changed()
            server.set(at, data)
            return server.tag(at)
        }
    }

    override fun move(from: String, to: String) {
        val a = real(from, true)
        val b = real(to, true)
        writes.add("move $from $to")
        synchronized(server) {
            if (!server.exists(a)) throw Cloud.NotFound("nothing to move")
            parentThere(b)
            if (server.exists(b)) throw Cloud.Changed()
            // A received folder: only its place in the recipient's files changes.
            server.shares.firstOrNull { it.with == user && it.mount == from }?.let {
                it.mount = to
                return
            }
            server.move(a, b)
        }
    }

    override fun checkOwn(path: String) {
        real(path)
    }

    override fun mkdir(path: String) {
        val at = real(path, true)
        answer("mkdir $path")
        if (at !in server.folders) {
            val parent = at.substringBeforeLast('/', "")
            // As WebDAV: a folder is only made inside one that is there.
            if (parent.isNotEmpty() && !server.exists(parent)) throw IOException("mkdir: HTTP 409")
            writes.add("mkdir $path")
            server.folders.add(at)
        }
    }

    override fun delete(path: String) {
        val at = real(path, true)
        writes.add("delete $path")
        server.delete(at)
    }

    /** As Nextcloud, does not propose the account itself. */
    override fun resolve(typed: String): String? = typed.trim().lowercase().takeIf { it != user }

    override fun share(path: String, account: String, note: String): Long {
        guard?.checkShare(path)
        writes.add("share $path")
        val id = server.next()
        server.shares.add(Server.Share(id, user, path, account, note))
        return id
    }

    override fun unshare(shareId: Long) {
        server.shares.removeAll { it.id == shareId }
    }

    override fun received(): List<Cloud.Received> = server.shares.filter { it.with == user }.map {
        Cloud.Received("/${it.mount}", it.mount, it.owner, it.note, it.id)
    }
}

class MemoryStorage : PondStorage {
    private var account: LoginFlow.Account? = null
    private var groups: String? = null
    override fun loadAccount() = account
    override fun saveAccount(account: LoginFlow.Account?) {
        this.account = account
    }
    override fun loadGroups() = groups
    override fun saveGroups(text: String?) {
        groups = text
    }
}

class TestApp : App() {
    val server = Server().apply { load("ann", "Notes") }
    val cloud = FakeCloud(server, "ann")
    val secrets = ConcurrentHashMap<String, String>()
    @Volatile var brokenSecrets = false

    /** FileProvider remembers the folders of the first app it meets; here each test has an app, and folders, of its own. */
    override fun onCreate() {
        super.onCreate()
        val known = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
        (known.get(null) as MutableMap<*, *>).clear()
    }

    override fun makeHost(): Host {
        val fake = cloud
        return object : Host(this, MemoryStorage()) {
            override fun connect(account: LoginFlow.Account, guard: Confinement): Cloud = fake.also { it.guard = guard }
            override fun secret(name: String) = object : Secret {
                override fun read() = if (brokenSecrets) throw IOException("no key") else secrets[name]
                override fun write(text: String) {
                    secrets[name] = text
                }
            }
        }
    }
}

val testApp: TestApp get() = ApplicationProvider.getApplicationContext<Context>() as TestApp

fun idle() = shadowOf(Looper.getMainLooper()).idle()

/** Waits for the sync thread, then runs what it sent to the screens. */
fun settle() {
    testApp.library.idle()
    idle()
}

fun signIn() {
    testApp.pond.signedIn(LoginFlow.Account("https://localhost:1", "ann", "secret"))
    idle()
}

fun signInAndSync() {
    signIn()
    testApp.library.sync()
    settle()
}

fun sync(full: Boolean = false, remove: Boolean = false) {
    testApp.library.sync(full, remove)
    settle()
}

/** All the text a view shows. */
fun texts(view: View): List<String> = when (view) {
    is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
    is TextView -> listOf(view.text.toString())
    else -> emptyList()
}
