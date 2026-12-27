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

/** The synthetic notes of src/test/resources/fixture. */
val fixture: File by lazy { File(Fakes::class.java.getResource("/fixture")!!.toURI()) }

private object Fakes

private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }

/** Every file of the fixture with its content. */
fun snapshot(): Map<String, String> = fixture.walkTopDown().filter { it.isFile }
    .associate { it.relativeTo(fixture).invariantSeparatorsPath to hash(it.readBytes()) }

/** A server whose "Notes-test" folder is the fixture. It records, and refuses, every attempt to change it. */
class FakeCloud : Cloud {
    val writes = ArrayList<String>()
    val asked = ArrayList<String>()
    var offline = false
    /** Files hidden from the listing, as if removed on the server. */
    val removed = HashSet<String>()

    private fun file(path: String): File {
        if (offline) throw IOException("offline")
        check(path == "Notes-test" || path.startsWith("Notes-test/")) { "outside the notes folder: $path" }
        return File(fixture, path.removePrefix("Notes-test").removePrefix("/"))
    }

    override fun list(path: String): List<Cloud.Entry> {
        asked.add("list $path")
        return file(path).listFiles().orEmpty().filter { "$path/${it.name}" !in removed }.sortedBy { it.name }.map { f ->
            val tag = hash(f.walkTopDown().filter { it.isFile }.joinToString { it.name + hash(it.readBytes()) }.toByteArray())
            Cloud.Entry(f.name, tag, f.isDirectory, 1_700_000_000_000L + f.name.length * 1000L)
        }
    }

    override fun get(path: String): ByteArray {
        asked.add("get $path")
        return file(path).takeIf { it.isFile }?.readBytes() ?: throw Cloud.NotFound("not found")
    }

    private fun write(what: String): Nothing {
        writes.add(what)
        throw AssertionError("the app tried to write: $what")
    }

    override fun put(path: String, data: ByteArray) = write("put $path")
    override fun mkdir(path: String) = write("mkdir $path")
    override fun delete(path: String) = write("delete $path")
    override fun resolve(typed: String): String? = null
    override fun share(path: String, account: String, note: String): Long = write("share $path")
    override fun unshare(shareId: Long) = write("unshare")
    override fun received(): List<Cloud.Received> = emptyList()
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
    val cloud = FakeCloud()

    override fun makeHost(): Host {
        val fake = cloud
        return object : Host(this, MemoryStorage()) {
            override fun connect(account: LoginFlow.Account, guard: Confinement): Cloud = fake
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

/** All the text a view shows. */
fun texts(view: View): List<String> = when (view) {
    is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
    is TextView -> listOf(view.text.toString())
    else -> emptyList()
}
