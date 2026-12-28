package io.github.vipemee.lilypad

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class LibraryTest {
    private val library get() = testApp.library

    private fun search(query: String) = library.index.search(query, 5, 100).map { it.first.id }

    @Test fun copiesAndIndexesTheNotesWithoutChangingTheServer() {
        val before = snapshot()
        Prefs.setKeep(testApp, Keep.ALL)
        signInAndSync()
        assertNull(library.problem)
        assertEquals(listOf("Hostile.md", "Welcome.md"), library.index.notes("").map { it.path }.sorted())
        assertEquals(listOf("Kitchen" to 2, "Projects" to 2), library.folders("").sortedBy { it.first })
        assertEquals("a folder of pictures only is not shown", listOf("Projects/Pond garden" to 1), library.folders("Projects"))
        assertTrue(library.files().none { ".obsidian" in it })
        val plan = library.index.note("Projects/Pond garden/Planting plan.md")!!
        assertEquals("Planting plan", plan.title)
        assertEquals("../resources/water lily.png", plan.image)
        assertNotNull(library.stored("Projects/resources/water lily.png"))
        assertEquals(emptyList<String>(), testApp.cloud.writes)
        assertEquals(before, snapshot())
    }

    @Test fun searchRanksForgivesTyposAndIgnoresAccents() {
        signInAndSync()
        assertEquals(listOf("Kitchen/Crêpes.md"), search("crepes"))
        assertEquals(listOf("Projects/Pond garden/Planting plan.md"), search("etang"))
        assertEquals("a typo", listOf("Projects/Pond garden/Planting plan.md"), search("reedz"))
        assertEquals("a title first", "Projects/Pond garden/Planting plan.md", search("plan").first())
        assertEquals(listOf("Kitchen/Crêpes.md"), search("flour batter"))
        assertEquals(emptyList<String>(), search("zzzz"))
        assertEquals(emptyList<String>(), search("\"* - ("))
    }

    @Test fun removedNotesGoAndNothingGoesWhenTheFolderLooksEmpty() {
        signInAndSync()
        testApp.cloud.removed.add("Notes/Welcome.md")
        library.sync(full = true)
        settle()
        assertNull(library.index.note("Welcome.md"))
        assertTrue(search("synthetic").isEmpty())

        fixture.list()!!.forEach { testApp.cloud.removed.add("Notes/$it") }
        library.sync(full = true)
        settle()
        assertNotNull(library.problem)
        assertNotNull(library.index.note("Kitchen/Crêpes.md"))
    }

    @Test fun withoutNetworkTheCopyStaysReadable() {
        signInAndSync()
        testApp.cloud.offline = true
        library.sync(full = true)
        settle()
        assertNotNull(library.problem)
        assertNotNull(library.text("Welcome.md"))
    }

    @Test fun aPullListsOnlyWhatChangedAndEverythingAgainAfterATime() {
        signInAndSync()
        fun listed(): List<String> {
            testApp.cloud.asked.clear()
            sync(full = library.fullDue)
            return testApp.cloud.asked.filter { it.startsWith("list Notes") }
        }
        assertEquals(listOf("list Notes"), listed())
        testApp.server.set("ann:Notes/Projects/Pond garden/Planting plan.md", "changed deep down".toByteArray())
        assertEquals(listOf("list Notes", "list Notes/Projects", "list Notes/Projects/Pond garden"), listed().filter { "resources" !in it })
        assertEquals("changed deep down", library.text("Projects/Pond garden/Planting plan.md"))
        Setting.FULL_CHECK_HOURS.set(testApp, 0)
        assertTrue(listed().size > 3)
    }

    @Test fun picturesLeftForLaterAreFetchedWhenOpened() {
        Prefs.setKeep(testApp, Keep.OPENED)
        signInAndSync()
        val frog = "Projects/Pond garden/resources/frog.png"
        assertNull(library.stored(frog))
        assertNotNull(library.fetch(frog))
        assertNotNull(library.stored(frog))
        testApp.cloud.asked.clear()
        library.fetch(frog)
        assertTrue(testApp.cloud.asked.isEmpty())
    }

    @Test fun signingOutRemovesTheCopyAndTheMarks() {
        signInAndSync()
        testApp.marks.pin("Welcome.md", true)
        testApp.pond.signOut()
        settle()
        assertTrue(library.items.isEmpty())
        assertTrue(library.index.notes("").isEmpty())
        assertTrue(File(testApp.filesDir, "notes").walk().none { it.isFile })
        assertTrue(testApp.marks.pins.isEmpty())
    }

    @Test fun anotherFolderStartsFromNothing() {
        signInAndSync()
        library.changeFolder("Journal2")
        settle()
        assertTrue(library.items.isEmpty())
        assertTrue(library.index.notes("").isEmpty())
    }

    @Test fun theReadViewIsAnsweredByTheAppAlone() {
        signInAndSync()
        val page = ReaderPage(testApp, library, "Projects/Pond garden")
        fun status(url: String) = page.respond(Uri.parse(url))!!.statusCode
        val base = "https://lilypad.invalid"

        assertEquals(200, status("$base/reader/index.html"))
        assertEquals(200, status("$base/reader/vendor/mermaid.min.js"))
        assertEquals(200, status("$base/reader/vendor/katex/fonts/KaTeX_Main-Regular.woff2"))
        // As the page asks for "../resources/water lily.png", which markdown-it writes with "%20".
        assertEquals(200, status("$base/file?p=..%2Fresources%2Fwater%2520lily.png"))
        assertEquals(200, status("$base/file?w=frog.png"))
        for (refused in listOf(
            "$base/file?p=..%2F..%2F..%2Fsync.json", "$base/file?p=%252e%252e%2F%252e%252e%2F%252e%252e%2Fsync.json",
            "$base/file?p=%2Fetc%2Fhosts", "$base/reader/..%2F..%2Fsync.json", "$base/reader/../AndroidManifest.xml",
            "$base/", "https://example.org/reader/index.html", "http://lilypad.invalid/reader/index.html", "file:///etc/hosts",
        )) {
            assertEquals(refused, 404, status(refused))
        }
        assertEquals(ReaderPage.POLICY, page.respond(Uri.parse("$base/reader/index.html"))!!.responseHeaders["Content-Security-Policy"])
        assertNull(page.respond(Uri.parse("data:image/png;base64,AA==")))
        // The page file itself carries the same policy.
        assertTrue(testApp.assets.open("reader/index.html").bufferedReader().readText().contains(ReaderPage.POLICY))
    }
}
