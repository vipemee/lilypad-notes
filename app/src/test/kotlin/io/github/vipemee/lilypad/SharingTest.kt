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
import io.github.vipemee.pond.ui.groupMark
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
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
import java.io.IOException
import java.nio.ByteBuffer

/** A shared folder between the app and another member, whose phone is reduced to its files. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class SharingTest {
    private val server get() = testApp.server
    private val library get() = testApp.library
    private val ann get() = testApp.pond
    private fun remote(path: String) = server.text("ann:Notes/$path")

    /** Bob's phone: pond-kit for the group, and a map for the folder. */
    private inner class Bob : ShareLocal {
        val files = LinkedHashMap<String, String>()
        private var memory = ShareMemory()
        private var remembered = ""
        private val cloud = FakeCloud(server, "bob")
        /** Set to the folder name when Bob is the one sharing. */
        var sharing: String? = null
        /** As after "Remove them". */
        var allow = false
        var sid = ""
        var stopped = false
        /** The one who shares has encrypted it. */
        var locked = false

        private val work = object : SyncWork {
            override fun exchange(session: Pond.Session, group: GroupState) {
                val root = if (sid.isEmpty()) group.folder else "${group.folder}/s-$sid"
                val folder = sharing
                if (folder != null) {
                    val head = ByteBuffer.allocate(8).putLong(group.epoch).array()
                    val aad = "${group.groupId}/share.bin@${group.epoch}".toByteArray()
                    val says = JSONObject().put("name", folder).put("id", sid).put("stopped", stopped).put("locked", locked)
                    session.cloud.put("${group.folder}/share.bin", head + AesGcm.seal(group.keys.getValue(group.epoch), says.toString().toByteArray(), aad))
                    if (stopped) return
                    if (sid.isNotEmpty()) session.cloud.mkdir(root)
                }
                val remote = object : ShareRemote {
                    override fun list(folder: String) = session.cloud.list("$root/$folder").map { it.name to it.tag }
                    override fun get(path: String) = session.cloud.get("$root/$path")
                    override fun put(path: String, data: ByteArray) = session.cloud.put("$root/$path", data)
                    override fun mkdir(folder: String) = session.cloud.mkdir("$root/$folder")
                }
                // A new sharing starts with an empty memory.
                if (remembered != sid) {
                    remembered = sid
                    memory = ShareMemory()
                }
                val keys = object : ShareKeys {
                    override val epoch get() = group.epoch
                    override fun key(epoch: Long) = group.keys[epoch]
                }
                ShareSync(
                    if (sid.isEmpty()) group.groupId else "${group.groupId}/$sid", group.memberId, group.members.map { it.id }.toSet(), remote, this@Bob, memory, keys,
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
        ann.setData(id, JSONObject().put("folder", "Projects").put("notes", "Notes").put("outside", false))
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

    private val jobs get() = testApp.getSystemService(android.app.job.JobScheduler::class.java)

    /** Android runs one of the app's jobs, with no screen open. */
    private fun <T : android.app.job.JobService> runJob(job: Class<T>) {
        val service = Robolectric.buildService(job).create().get()
        assertTrue(service.onStartJob(org.robolectric.shadow.api.Shadow.newInstanceOf(android.app.job.JobParameters::class.java)))
        await { org.robolectric.Shadows.shadowOf(service).isJobFinished }
        settle()
    }

    @Test fun theAppSyncsInTheBackgroundWhileSignedIn() {
        assertNull(jobs.getPendingJob(SyncJob.ID))
        signInAndSync()
        val job = jobs.getPendingJob(SyncJob.ID)!!
        assertEquals(30 * 60_000L, job.intervalMillis)
        assertTrue(job.isPersisted)
        server.set("ann:Notes/From the website.md", "hello".toByteArray())
        runJob(SyncJob::class.java)
        assertEquals("hello", library.text("From the website.md"))
        ann.signOut()
        idle()
        assertNull(jobs.getPendingJob(SyncJob.ID))
    }

    @Test fun someoneInvitedGetsTheFolderWithoutTheCreatorOpeningTheApp() {
        val bob = Bob()
        signInAndSync()
        val id = ann.now { create("Family") }
        ann.setData(id, JSONObject().put("folder", "Projects").put("notes", "Notes").put("outside", false))
        round()
        ann.now { invite(id, "bob") }
        bob.pond.now { join(invitations().single()) }
        assertTrue(jobs.getPendingJob(io.github.vipemee.pond.JoinJob.ID) != null)
        runJob(io.github.vipemee.pond.JoinJob::class.java)
        assertEquals(2, ann.views.single().members.size)
        bob.pond.round()
        assertTrue(bob.pond.views.single().joined)
        assertTrue(bob.files.keys.toString(), "Budget notes.md" in bob.files)
    }

    private fun marks(view: View): List<String> = listOfNotNull((view as? ImageView)?.contentDescription?.toString()) +
        ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { marks(g.getChildAt(it)) } } ?: emptyList())

    /** Each row of the notes screen: its first text and its marks. */
    private fun rows(screen: MainActivity) = screen.adapter.rows.map { it() }.associate { texts(it).first() to marks(it) }

    @Test fun whatIsSharedIsMarkedInTheLists() {
        val bob = Bob()
        shareProjects(bob)
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        val rows = rows(screen)
        assertEquals(listOf("Folder shared with Family"), rows.getValue("Projects"))
        assertEquals(emptyList<String>(), rows.getValue("Kitchen"))
        assertEquals(emptyList<String>(), rows.getValue("Welcome"))
        assertTrue(isShared("Projects/Pond garden/Planting plan.md", testApp.sharedFolders()))
        assertFalse(isShared("Projects other/a.md", testApp.sharedFolders()))
        screen.adapter.rows.map { it() }.first { "Projects" == texts(it).first() }.performClick()
        assertEquals(listOf("Folder shared with Family"), rows(screen).getValue("Pond garden"))
        assertEquals(listOf("Note shared with Family"), rows(screen).getValue("Budget notes"))
    }

    private fun images(view: View): List<ImageView> = listOfNotNull(view as? ImageView) +
        ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { images(g.getChildAt(it)) } } ?: emptyList())

    @Test fun theMarkHasTheColourOfTheGroupThatReachesTheFolder() {
        val bob = Bob()
        val family = shareProjects(bob)
        val work = ann.now { create("Work") }
        ann.setData(work, JSONObject().put("folder", "Kitchen").put("notes", "Notes").put("outside", false))
        assertEquals(2, ann.views.map { it.color }.toSet().size)
        ann.setColor(family, 2)
        ann.setColor(work, 3)
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        fun mark(name: String) = screen.adapter.rows.map { it() }.first { name == texts(it).first() }.let { images(it) }
            .single { it.contentDescription?.contains("shared with") == true }
        assertEquals("Folder shared with Work", mark("Kitchen").contentDescription)
        assertEquals(screen.groupMark(2).colorFilter, mark("Projects").colorFilter)
        assertEquals(screen.groupMark(3).colorFilter, mark("Kitchen").colorFilter)
        ann.setColor(work, 5)
        settle()
        assertEquals(screen.groupMark(5).colorFilter, mark("Kitchen").colorFilter)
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
        val at = all.indexOf("Shared with this group")
        assertEquals(all.toString(), listOf("Kitchen (2)", "With all its notes and subfolders"), all.subList(at + 1, at + 3))
        assertFalse("only the folder is named", all.any { "Cake" in it })
    }

    @Test fun picturesOutsideAreListedAndManyDeletionsAreAsked() {
        val bob = Bob()
        signInAndSync()
        val (can, cannot) = outsideFiles(library, "Pond garden")
        assertTrue("$can $cannot", can.all { it.startsWith("../") } && cannot.isEmpty())
        val id = shareProjects(bob)
        // Under three deletions nothing is asked: there are to be more than that.
        (1..2).forEach { bob.files["Extra $it.md"] = "extra $it" }
        together(bob)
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

    private fun groupsScreen(): List<String> {
        val screen = Robolectric.buildActivity(GroupsActivity::class.java).setup().get()
        settle()
        return texts(screen.findViewById(android.R.id.content))
    }

    @Test fun stoppingKeepsTheGroupAndEveryCopy() {
        val bob = Bob()
        val id = shareProjects(bob)
        assertTrue(groupsScreen().any { it.equals("Stop sharing", ignoreCase = true) })
        val mine = library.text("Projects/Budget notes.md")
        // What "Stop sharing" records, once confirmed.
        ann.setData(id, JSONObject().put("ending", true).put("sid", ann.data(id)!!.optString("sid")))
        together(bob)
        assertEquals("the group stays", 2, ann.views.single().members.size)
        assertTrue("nothing left of it", server.files.keys.none { "/objects/" in it || "/blobs/" in it })
        assertEquals(mine, library.text("Projects/Budget notes.md"))
        assertTrue("Budget notes.md" in bob.files)
        assertFalse(ann.data(id)!!.has("ending"))
        assertTrue(groupsScreen().any { it.equals("Share a folder", ignoreCase = true) })
    }

    @Test fun aMemberKeepsTheCopyWhenTheCreatorStopsAndANewSharingStartsAfresh() {
        signInAndSync()
        val bob = Bob().apply {
            sharing = "Trip"
            sid = "0123456789abcdef"
            files["a.md"] = "first"
        }
        val id = group(bob.pond, ann, "ann")
        repeat(2) {
            bob.pond.round()
            round()
        }
        assertEquals("first", remote("Trip/a.md"))
        bob.stopped = true
        bob.pond.round()
        round()
        assertEquals("Trip", ann.data(id)!!.optString("ended"))
        assertFalse(ann.data(id)!!.has("folder"))
        assertEquals("the copy stays", "first", remote("Trip/a.md"))
        assertTrue(groupsScreen().any { "stopped sharing" in it })

        // Shared again under the same name: another folder, and nothing of the old copy goes to the group.
        bob.stopped = false
        bob.sid = "fedcba9876543210"
        bob.files.clear()
        bob.files["b.md"] = "second"
        repeat(2) {
            bob.pond.round()
            round()
        }
        assertEquals("second", remote("Trip (2)/b.md"))
        assertNull(remote("Trip (2)/a.md"))
        assertEquals("first", remote("Trip/a.md"))
        assertFalse("a.md" in bob.files)
    }

    // ── from the former default to "Notes" ────────────────────────────────

    private fun under(folder: String) = server.files.filterKeys { it.startsWith("ann:$folder/") }.mapValues { String(it.value) }

    private fun moveToNotes() {
        asLeftByBeta7()
        startBeta8()
        repeat(2) {
            round()
            bob.pond.round()
        }
        round()
    }

    private lateinit var bob: Bob

    /** The phone invited to a share: the app is the member. */
    private fun invited() {
        onOldDefault()
        signInAndSync()
        bob = Bob().apply {
            sharing = "Trip"
            files["a.md"] = "first"
            files["sub/b.md"] = "second"
            files["resources/p.png"] = "picture"
        }
        group(bob.pond, ann, "ann")
        together(bob)
        assertEquals("first", server.text("ann:Notes-test/Trip/a.md"))
    }

    @Test fun anInvitedPhoneMovesWithItsSharedFolder() {
        invited()
        val old = under("Notes-test")
        val theirs = LinkedHashMap(bob.files)
        testApp.cloud.writes.clear()

        moveToNotes()

        assertEquals("Notes", Prefs.folder(testApp))
        assertEquals("first", remote("Trip/a.md"))
        assertEquals("second", remote("Trip/sub/b.md"))
        assertEquals("picture", remote("Trip/resources/p.png"))
        assertFalse(server.exists("ann:Notes/Trip (2)"))
        assertEquals("the former folder is left as it is", old, under("Notes-test"))
        assertEquals("nothing changes for the others", theirs, bob.files)
        assertTrue(testApp.cloud.writes.toString(), testApp.cloud.writes.none { it.startsWith("delete") || it.startsWith("move") })

        // And the sharing goes on both ways, deletions too.
        val opened = library.open("Trip/a.md")!!
        library.save("Trip/a.md", "from the phone".toByteArray(), opened)
        bob.files["c.md"] = "from bob"
        library.delete("Trip/sub/b.md")
        together(bob)
        round()
        assertEquals("from the phone", bob.files["a.md"])
        assertEquals("from bob", remote("Trip/c.md"))
        assertFalse("sub/b.md" in bob.files)
        assertEquals("second", server.text("ann:Notes-test/Trip/sub/b.md"))
    }

    @Test fun aCopyThatStopsHalfWayIsFinishedNextTime() {
        invited()
        val theirs = LinkedHashMap(bob.files)
        testApp.cloud.trouble = { if (it == "get Notes-test/Trip/sub/b.md") IOException("x: HTTP 500") else null }
        moveToNotes()
        assertNull(remote("Trip/sub/b.md"))
        assertEquals("nothing half done reaches the others", theirs, bob.files)
        testApp.cloud.trouble = null
        round()
        round()
        together(bob)
        assertEquals("first", remote("Trip/a.md"))
        assertEquals("second", remote("Trip/sub/b.md"))
        assertFalse(server.files.keys.any { "(2)" in it })
        assertEquals(theirs, bob.files)
    }

    /** The phone that shares "Projects": the app is the creator. */
    private fun creator() {
        onOldDefault()
        bob = Bob()
        signInAndSync()
        val id = group(ann, bob.pond, "bob")
        ann.setData(id, JSONObject().put("folder", "Projects").put("notes", "Notes-test").put("outside", false))
        together(bob)
        assertTrue("Budget notes.md" in bob.files)
    }

    @Test fun theSharersSameCopyInNotesIsUsed() {
        creator()
        server.load("ann", "Notes")
        val notes = under("Notes")
        val theirs = LinkedHashMap(bob.files)
        testApp.cloud.writes.clear()

        moveToNotes()

        assertEquals("Notes", Prefs.folder(testApp))
        assertEquals(notes, under("Notes"))
        assertFalse(server.exists("ann:Notes/Projects (2)"))
        assertEquals(theirs, bob.files)
        assertTrue(testApp.cloud.writes.toString(), testApp.cloud.writes.none { it.startsWith("delete") || it.startsWith("move") })
        bob.files["New.md"] = "from bob"
        together(bob)
        round()
        assertEquals("from bob", remote("Projects/New.md"))
    }

    @Test fun otherNotesOfTheSameFolderNameNeverReachTheGroup() {
        creator()
        server.load("ann", "Notes")
        server.set("ann:Notes/Projects/Private.md", "private".toByteArray())
        server.set("ann:Notes/Projects/Budget notes.md", "the real budget".toByteArray())
        val notes = under("Notes")
        val theirs = LinkedHashMap(bob.files)

        moveToNotes()

        assertEquals(theirs, bob.files)
        assertEquals("private", remote("Projects/Private.md"))
        assertEquals("the real budget", remote("Projects/Budget notes.md"))
        assertEquals(notes, under("Notes").filterKeys { !it.startsWith("ann:Notes/Projects (2)/") })
        assertEquals(under("Notes-test").filterKeys { "/Projects/" in it }.values.toSet(), under("Notes/Projects (2)").values.toSet())
        // The one copy goes on being shared, under its first name for the others.
        bob.files["New.md"] = "from bob"
        together(bob)
        round()
        assertEquals("from bob", remote("Projects (2)/New.md"))
        assertNull(remote("Projects/New.md"))
        assertFalse(bob.files.keys.any { "Private" in it })
    }

    @Test fun anUnsentChangeOfASharedNoteIsSentThenThePhoneMoves() {
        creator()
        testApp.cloud.offline = true
        val opened = library.open("Projects/Budget notes.md")!!
        library.save("Projects/Budget notes.md", "not sent yet".toByteArray(), opened)
        asLeftByBeta7()
        startBeta8()
        assertEquals("Notes-test", Prefs.folder(testApp))
        testApp.cloud.offline = false

        together(bob)
        together(bob)

        assertEquals("Notes", Prefs.folder(testApp))
        assertEquals("not sent yet", server.text("ann:Notes-test/Projects/Budget notes.md"))
        assertEquals("not sent yet", remote("Projects/Budget notes.md"))
        assertEquals("not sent yet", bob.files["Budget notes.md"])
        assertFalse(bob.files.keys.any { "conflict" in it })
    }

    @Test fun switchingBackAndForthKeepsOneCopyOnEachSide() {
        invited()
        moveToNotes()
        val theirs = LinkedHashMap(bob.files)
        library.changeFolder("Notes-test")
        Prefs.allowWrite(testApp, true)
        repeat(2) { together(bob) }
        library.changeFolder("Notes")
        repeat(2) { together(bob) }
        assertEquals(theirs, bob.files)
        assertFalse(server.files.keys.any { "(2)" in it })
    }

    /** The first real test: a member who never had a notes folder, 83 notes and pictures, a slow server. */
    private fun recipes(bob: Bob) {
        bob.sharing = "Recipes"
        (1..83).forEach { bob.files["Recipe $it.md"] = "# Recipe $it\n![](resources/p${it % 8}.png)\n" }
        (0..7).forEach { bob.files["resources/p$it.png"] = "picture $it" }
    }

    private fun arrived() = server.files.keys.count { it.startsWith("ann:Notes/Recipes/") }

    @Test fun aMemberWithoutANotesFolderReceivesEverythingFromASlowThrottlingServer() {
        server.delete("ann:Notes")
        signInAndSync()
        val bob = Bob().also { recipes(it) }
        group(bob.pond, ann, "ann")
        bob.pond.round()
        var requests = 0
        testApp.cloud.trouble = { request ->
            Thread.sleep(1)
            if (++requests % 17 == 0) IOException("x: HTTP 429") else null
        }
        var rounds = 0
        while ((arrived() < 91 || library.journal!!.pending > 0) && rounds++ < 12) round()
        assertEquals("after $rounds rounds", 91, arrived())
        assertEquals(0, library.journal!!.pending)
        assertTrue("$requests requests", requests < 700)
        testApp.cloud.trouble = null
        round()
        round()
        // Once all is there, an unchanged shared folder costs a few requests, not two for each file.
        testApp.cloud.asked.clear()
        round()
        assertTrue(testApp.cloud.asked.joinToString(), testApp.cloud.asked.size < 30)
    }

    @Test fun uploadsThatFailDoNotStopReceivingAndAreSentLater() {
        server.delete("ann:Notes")
        signInAndSync()
        val bob = Bob().also { recipes(it) }
        testApp.cloud.trouble = { request -> if (request.startsWith("put Notes") || request.startsWith("mkdir Notes")) IOException("put: HTTP 507") else null }
        group(bob.pond, ann, "ann")
        bob.pond.round()
        round()
        assertEquals(91, library.files().count { it.startsWith("Recipes/") })
        assertEquals("kept to be sent " + (library.files().filter { it.startsWith("Recipes/") } - library.journal!!.dirty().keys) + server.files.keys.filter { "Recipe" in it && "Notes" in it }, 91, library.journal!!.pending)
        bob.files["Later.md"] = "added while nothing could be sent"
        bob.pond.round()
        round()
        assertEquals("added while nothing could be sent", library.text("Recipes/Later.md"))
        testApp.cloud.trouble = null
        round()
        assertEquals(92, arrived())
        assertEquals(0, library.journal!!.pending)
    }

    @Test fun aReadOnlyFolderNeitherSendsNorReceives() {
        server.load("ann", "Journal2")
        Prefs.setFolder(testApp, "Journal2")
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
        assertNull(server.text("ann:Journal2/Trip/a.md"))
        assertTrue(testApp.cloud.writes.toString(), testApp.cloud.writes.none { "Journal2" in it })
    }

    private fun sealed(folder: String) = server.files.keys.filter { it.startsWith("ann:Notes/$folder/") }.let { all ->
        all.size > 1 && all.all { it.endsWith(".lilypad") || it.endsWith("lilypad-locked.json") }
    }

    @Test fun aSharedFolderIsEncryptedAndTheOthersStillReadIt() {
        val bob = Bob()
        val id = shareProjects(bob)
        val before = bob.files.toMap()
        library.lock("Projects")
        together(bob)
        assertTrue(sealed("Projects"))
        assertEquals("nothing changed for the other", before, bob.files.toMap())
        bob.files["Budget notes.md"] = "from bob"
        together(bob)
        assertEquals("from bob", library.text("Projects/Budget notes.md"))
        assertTrue(sealed("Projects"))
        val said = server.files.entries.first { it.key.endsWith("/share.bin") }.value
        assertFalse(String(said, Charsets.ISO_8859_1).contains("locked"))
        assertTrue(ann.data(id)!!.optString("announced").endsWith(":locked"))
        assertTrue(groupsScreen().any { "This folder is encrypted" in it })
    }

    @Test fun aMemberEncryptsTheCopyOfAFolderSharedEncrypted() {
        signInAndSync()
        val bob = Bob()
        recipes(bob)
        bob.locked = true
        group(bob.pond, ann, "ann")
        together(bob)
        together(bob)
        assertTrue(arrived() > 1)
        assertTrue(server.files.keys.filter { it.startsWith("ann:Notes/Recipes") }.toString(), sealed("Recipes"))
        assertTrue(library.files().any { it.startsWith("Recipes/") })
        // It is theirs: decrypted by hand, it stays so.
        library.unlock("Recipes")
        together(bob)
        together(bob)
        assertFalse(library.isLocked("Recipes"))
        assertTrue(server.files.keys.none { it.startsWith("ann:Notes/Recipes/") && it.endsWith(".lilypad") })
        assertEquals(library.files().count { it.startsWith("Recipes/") }, bob.files.size)
    }

    @Test fun aSharedFolderStaysSharedUnderAnotherNameAndPlace() {
        val bob = Bob()
        val id = shareProjects(bob)
        val before = bob.files.keys.toSet()
        fun move(path: String, folder: String, name: String) = library.moveFolder(path, folder, name) { testApp.sharedMoved(path, it) }
        assertEquals("Plans", move("Projects", "", "Plans"))
        bob.files["Budget notes.md"] = bob.files.getValue("Budget notes.md") + "\nfrom bob\n"
        together(bob)
        assertEquals("nothing deleted, nothing doubled for the other", before, bob.files.keys.toSet())
        assertTrue(remote("Plans/Budget notes.md")!!.contains("from bob"))
        assertEquals("Plans", ann.data(id)!!.optString("folder"))
        assertTrue(server.text("ann:LilyPad/shares.json")!!.contains("Plans"))

        // With the folder that holds it.
        assertEquals("Kitchen/Plans", move("Plans", "Kitchen", "Plans"))
        assertEquals("Cooking", move("Kitchen", "", "Cooking"))
        val opened = library.open("Cooking/Plans/Budget notes.md")!!
        library.save("Cooking/Plans/Budget notes.md", "from ann".toByteArray(), opened)
        together(bob)
        assertEquals("from ann", bob.files["Budget notes.md"])
        assertEquals(before, bob.files.keys.toSet())
        assertNull(remote("Projects/Budget notes.md"))
        assertEquals(listOf("Cooking/Plans"), testApp.sharedFolders())
    }

    @Test fun aSharedFolderIsRenamedWhileItIsBeingExchanged() {
        val bob = Bob()
        val id = shareProjects(bob)
        val before = bob.files.keys.toSet()
        bob.files["New.md"] = "new"
        bob.pond.round()
        var renamed = false
        testApp.cloud.trouble = { request ->
            // In the middle of the exchange, on its own thread.
            if (!renamed && "/objects/" in request) {
                renamed = true
                library.moveFolder("Projects", "", "Plans") { testApp.sharedMoved("Projects", it) }
            }
            null
        }
        repeat(2) { runCatching { round() } }
        testApp.cloud.trouble = null
        assertTrue(renamed)
        together(bob)
        assertEquals("Plans", ann.data(id)!!.optString("folder"))
        assertEquals(before + "New.md", bob.files.keys.toSet())
        assertEquals("new", remote("Plans/New.md"))
        assertTrue(server.files.keys.none { it.startsWith("ann:Notes/Projects") })
    }

    @Test fun aSharedFolderIsNotDeletedWhileItIsShared() {
        val bob = Bob()
        val id = shareProjects(bob)
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        fun ask(path: String): String {
            screen.deleteFolder(path)
            idle()
            return (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString()
        }
        assertTrue(ask("Projects").contains("First stop sharing"))
        assertTrue(ask("Projects/Pond garden").contains("other members"))
        assertFalse(ask("Kitchen").contains("other members"))
        ann.setData(id, JSONObject().put("ending", true).put("sid", ann.data(id)!!.optString("sid")))
        assertTrue(ask("Projects").contains("LilyPad/trash"))
        library.deleteFolder("Projects")
        together(bob)
        testApp.library.sync(remove = true)
        settle()
        assertNull(remote("Projects/Budget notes.md"))
        assertTrue("the member keeps the copy", "Budget notes.md" in bob.files)
    }
}
