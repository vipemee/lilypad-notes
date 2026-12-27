package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.AesGcm
import io.github.vipemee.lilypad.core.ShareKeys
import io.github.vipemee.lilypad.core.ShareLocal
import io.github.vipemee.lilypad.core.ShareMemory
import io.github.vipemee.lilypad.core.ShareRemote
import io.github.vipemee.lilypad.core.ShareSync
import io.github.vipemee.pond.Cloud
import io.github.vipemee.pond.Confinement
import io.github.vipemee.pond.GroupState
import io.github.vipemee.pond.LoginFlow
import io.github.vipemee.pond.Pond
import io.github.vipemee.pond.SyncWork
import io.github.vipemee.pond.ui.GroupsActivity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

/** A shared folder between the app and another member, whose phone is reduced to its files. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class SharingTest {
    private val server get() = testApp.server
    private val library get() = testApp.library
    private val ann get() = testApp.pond
    private fun remote(path: String) = server.text("ann:Notes-test/$path")

    /** Bob's phone: pond-kit for the group, and a map for the folder. */
    private inner class Bob : ShareLocal {
        val files = LinkedHashMap<String, String>()
        private val memory = ShareMemory()
        private val cloud = FakeCloud(server, "bob")
        /** Set to the folder name when Bob is the one sharing. */
        var sharing: String? = null
        /** As after "Remove them". */
        var allow = false

        private val work = object : SyncWork {
            override fun exchange(session: Pond.Session, group: GroupState) {
                val root = group.folder
                val folder = sharing
                if (folder != null) {
                    val head = ByteBuffer.allocate(8).putLong(group.epoch).array()
                    val aad = "${group.groupId}/share.bin@${group.epoch}".toByteArray()
                    session.cloud.put("$root/share.bin", head + AesGcm.seal(group.keys.getValue(group.epoch), JSONObject().put("name", folder).toString().toByteArray(), aad))
                }
                val remote = object : ShareRemote {
                    override fun list(folder: String) = session.cloud.list("$root/$folder").map { it.name to it.tag }
                    override fun get(path: String) = session.cloud.get("$root/$path")
                    override fun put(path: String, data: ByteArray) = session.cloud.put("$root/$path", data)
                    override fun mkdir(folder: String) = session.cloud.mkdir("$root/$folder")
                }
                val keys = object : ShareKeys {
                    override val epoch get() = group.epoch
                    override fun key(epoch: Long) = group.keys[epoch]
                }
                ShareSync(
                    group.groupId, group.memberId, group.members.map { it.id }.toSet(), remote, this@Bob, memory, keys,
                    java.io.File(testApp.cacheDir, "bob-bases"), folder != null, 20, allow,
                ).run()
            }
        }

        val pond: Pond by lazy {
            val host = object : Host(testApp, MemoryStorage()) {
                override fun connect(account: LoginFlow.Account, guard: Confinement): Cloud = cloud.also { it.guard = guard }
                override fun syncWork(): SyncWork = work
                override fun joined(group: io.github.vipemee.pond.GroupView) = Unit
            }
            host.pond.also {
                it.signedIn(LoginFlow.Account("https://localhost:1", "bob", "secret"))
                idle()
            }
        }

        override fun files() = files.keys.toSet()
        override fun read(path: String) = files[path]?.toByteArray(Charsets.ISO_8859_1)
        override fun write(path: String, data: ByteArray) {
            files[path] = String(data, Charsets.ISO_8859_1)
        }
        override fun delete(path: String) {
            files.remove(path)
        }
    }

    private fun await(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!done() && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            idle()
        }
        assertTrue("timed out", done())
    }

    private fun <T> Pond.now(work: Pond.Session.() -> T): T {
        var result: Result<T>? = null
        run(work) { result = it }
        await { result != null }
        return result!!.getOrThrow()
    }

    private fun Pond.round() {
        var done = false
        sync { error -> assertNull(error); done = true }
        await { done }
        settle()
    }

    /** The app's notes, groups and shared folders. */
    private fun round() {
        var done = false
        testApp.syncAll { done = true }
        await { done }
        settle()
    }

    private fun together(bob: Bob) = repeat(2) {
        round()
        bob.pond.round()
    }

    private fun group(creator: Pond, member: Pond, login: String): String {
        val id = creator.now { create("Family") }
        creator.now { invite(id, login) }
        member.now { join(invitations().single()) }
        creator.round()
        member.round()
        return id
    }

    private fun shareProjects(bob: Bob): String {
        signInAndSync()
        val id = group(ann, bob.pond, "bob")
        ann.setData(id, JSONObject().put("folder", "Projects").put("notes", "Notes-test").put("outside", false))
        together(bob)
        return id
    }

    @Test fun aSharedFolderReachesTheMemberAndChangesComeBack() {
        val bob = Bob()
        shareProjects(bob)
        assertTrue(bob.files.keys.toString(), "Budget notes.md" in bob.files && "Pond garden/Planting plan.md" in bob.files)
        assertTrue("resources/water lily.png" in bob.files)
        assertFalse("nothing outside the folder", bob.files.keys.any { "Welcome" in it || "Shopping" in it })
        // Nothing of it is readable in the group folder.
        assertTrue(server.files.filterKeys { "/objects/" in it }.values.none { "Budget" in String(it) })

        bob.files["Budget notes.md"] = bob.files.getValue("Budget notes.md") + "\nfrom bob\n"
        bob.files["New.md"] = "hello from bob"
        together(bob)
        assertTrue(remote("Projects/Budget notes.md")!!.contains("from bob"))
        assertEquals("hello from bob", remote("Projects/New.md"))
        assertTrue("shown in the app", library.text("Projects/New.md") == "hello from bob")

        // A deletion goes to the trash, never a deletion on the server.
        testApp.cloud.writes.clear()
        bob.files.remove("New.md")
        together(bob)
        assertNull(remote("Projects/New.md"))
        assertTrue(server.files.keys.any { it.startsWith("ann:LilyPad/trash/") && it.endsWith("Projects/New.md") })
        assertTrue(testApp.cloud.writes.none { it.startsWith("delete Notes") })
    }

    @Test fun excludingAMemberChangesTheKeyAndKeepsTheirCopy() {
        val bob = Bob()
        val id = shareProjects(bob)
        val member = ann.views.single().members.first { it.account == "bob" }.id
        val before = server.files.filterKeys { "/objects/" in it }.mapValues { it.value.toList() }
        ann.now { exclude(id, member) }
        round()
        val after = server.files.filterKeys { "/objects/" in it }
        assertTrue("written again with the new key", before.keys.filter { it in after }.any { before[it] != after[it]!!.toList() })
        assertTrue("Budget notes.md" in bob.files)
        assertTrue(library.isFile("Projects/Budget notes.md"))
    }

    @Test fun theMemberReceivesInAFolderOfItsOwn() {
        signInAndSync()
        val bob = Bob().apply {
            sharing = "Kitchen"
            files["Cake.md"] = "flour and eggs"
        }
        group(bob.pond, ann, "ann")
        repeat(2) {
            bob.pond.round()
            round()
        }
        // "Kitchen" was there already: its notes are not given to the group.
        assertEquals("flour and eggs", remote("Kitchen (2)/Cake.md"))
        assertFalse(bob.files.keys.any { "Shopping" in it })
        assertTrue(server.text("ann:LilyPad/shares.json")!!.contains("Kitchen (2)"))
        val screen = Robolectric.buildActivity(GroupsActivity::class.java).setup().get()
        settle()
        val all = texts(screen.findViewById(android.R.id.content))
        assertTrue(all.toString(), all.any { "Shared folder: Kitchen (2)" in it })
    }

    @Test fun picturesOutsideAreListedAndManyDeletionsAreAsked() {
        val bob = Bob()
        signInAndSync()
        val (can, cannot) = outsideFiles(library, "Pond garden")
        assertTrue("$can $cannot", can.all { it.startsWith("../") } && cannot.isEmpty())
        val id = shareProjects(bob)
        bob.files.keys.filter { it.endsWith(".md") }.forEach { bob.files.remove(it) }
        bob.allow = true
        together(bob)
        assertTrue("asked first", library.isFile("Projects/Budget notes.md"))
        assertTrue(ann.data(id)!!.optInt("stopped") > 0)
        allowedDeletions.add(id)
        round()
        assertFalse(library.isFile("Projects/Budget notes.md"))
        // They are also a large part of all notes: the notes folder asks too before anything leaves it.
        assertTrue(library.stopped > 0)
        assertTrue(remote("Projects/Budget notes.md") != null)
        var done = false
        library.sync(remove = true) { done = true }
        await { done }
        settle()
        assertNull(remote("Projects/Budget notes.md"))
        assertTrue(server.files.keys.any { it.startsWith("ann:LilyPad/trash/") && it.endsWith("Projects/Budget notes.md") })
    }

    @Test fun aReadOnlyFolderNeitherSendsNorReceives() {
        server.load("ann", "Notes")
        Prefs.setFolder(testApp, "Notes")
        signInAndSync()
        val bob = Bob().apply {
            sharing = "Trip"
            files["a.md"] = "a"
        }
        group(bob.pond, ann, "ann")
        testApp.cloud.writes.clear()
        repeat(2) {
            bob.pond.round()
            round()
        }
        assertNull(server.text("ann:Notes/Trip/a.md"))
        assertTrue(testApp.cloud.writes.toString(), testApp.cloud.writes.none { "Notes" in it })
    }
}
