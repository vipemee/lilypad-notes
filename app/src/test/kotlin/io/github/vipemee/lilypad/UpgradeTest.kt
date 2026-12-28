package io.github.vipemee.lilypad

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** What beta7 kept about the folder is gone, as if this phone had only ever had its default. */
fun asLeftByBeta7() {
    prefs(testApp).edit().remove("folder").remove("allow_write").remove("beta8").remove("moving").commit()
}

/** What the first start of beta8 does. */
fun startBeta8() {
    Prefs.upgrade(testApp, testApp.library.copyOf)
    testApp.library.moveToDefault()
    settle()
}

/** A phone of beta7: "Notes-test" on the server and on the phone, no "Notes" folder. */
fun onOldDefault() {
    testApp.server.delete("ann:Notes")
    testApp.server.load("ann", "Notes-test")
    Prefs.setFolder(testApp, "Notes-test")
    Prefs.allowWrite(testApp, true)
}

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class UpgradeTest {
    private val library get() = testApp.library
    private val server get() = testApp.server
    private val cloud get() = testApp.cloud
    private val welcome = "Welcome.md"

    private fun under(folder: String) = server.files.filterKeys { it.startsWith("ann:$folder/") }.mapValues { String(it.value) }

    private fun round() {
        var done = false
        testApp.syncAll { done = true }
        val until = System.currentTimeMillis() + 60_000
        while (!done && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            idle()
        }
        assertTrue("timed out", done)
        settle()
    }

    private fun edit(path: String, more: String) {
        val opened = library.open(path)!!
        library.save(path, (String(opened.data) + more).toByteArray(), opened)
    }

    private fun nothingRemoved() = assertTrue(cloud.writes.toString(), cloud.writes.none { it.startsWith("delete") || it.startsWith("move") })

    @Test fun theDefaultFolderIsNotesAndReadingDoesNotMakeIt() {
        server.delete("ann:Notes")
        assertEquals("Notes", Prefs.folder(testApp))
        signInAndSync()
        round()
        assertTrue(library.writable)
        assertFalse(server.exists("ann:Notes"))
        assertEquals(emptyList<String>(), cloud.writes.filter { "Notes" in it })
    }

    @Test fun theFirstNoteMakesTheFolder() {
        server.delete("ann:Notes")
        signInAndSync()
        library.create("", "First")
        round()
        assertEquals("", server.text("ann:Notes/First.md"))
    }

    @Test fun aFirstNoteInAFolderMakesBoth() {
        server.delete("ann:Notes")
        signInAndSync()
        assertEquals("Ideas", library.createFolder("", "Ideas"))
        library.create("Ideas", "First", "one")
        round()
        assertEquals("one", server.text("ann:Notes/Ideas/First.md"))
    }

    @Test fun theDefaultFolderCanBeMadeReadOnly() {
        signInAndSync()
        Prefs.allowWrite(testApp, false)
        assertFalse(library.writable)
        assertTrue(runCatching { library.create("", "x") }.isFailure)
        Prefs.allowWrite(testApp, true)
        assertTrue(library.writable)
    }

    @Test fun aPhoneThatOnlyHadTheFormerDefaultMoves() {
        onOldDefault()
        signInAndSync()
        edit(welcome, "\nsent long ago\n")
        round()
        server.load("ann", "Notes")
        val before = under("Notes-test")
        val notes = under("Notes")
        cloud.writes.clear()

        asLeftByBeta7()
        startBeta8()
        round()

        assertEquals("Notes", Prefs.folder(testApp))
        assertTrue(library.writable)
        assertEquals(before, under("Notes-test"))
        assertEquals(notes, under("Notes"))
        nothingRemoved()
        with(Prefs) { assertTrue(testApp.movedNotice) }
        // The former previous versions wait for their folder.
        assertEquals(0, library.versions.list(welcome).size)
        library.changeFolder("Notes-test")
        assertEquals(1, library.versions.list(welcome).size)
        assertFalse("asked for again", library.writable)
    }

    @Test fun whatIsNotSentGoesToTheFormerFolderFirst() {
        onOldDefault()
        signInAndSync()
        server.load("ann", "Notes")
        val notes = under("Notes")
        cloud.offline = true
        edit(welcome, "\nnot sent yet\n")
        library.create("", "Draft", "a draft")
        library.createFolder("", "Empty")
        library.delete("Projects/Budget notes.md")

        asLeftByBeta7()
        startBeta8()
        assertEquals("Notes-test", Prefs.folder(testApp))
        assertTrue(library.writable)
        round()
        assertEquals("still offline", "Notes-test", Prefs.folder(testApp))
        assertEquals("a draft", library.text("Draft.md"))

        cloud.offline = false
        round()
        assertEquals("Notes", Prefs.folder(testApp))
        assertTrue(server.text("ann:Notes-test/$welcome")!!.endsWith("not sent yet\n"))
        assertEquals("a draft", server.text("ann:Notes-test/Draft.md"))
        assertTrue("ann:Notes-test/Empty" in server.folders)
        assertNull(server.text("ann:Notes-test/Projects/Budget notes.md"))
        assertTrue(server.files.keys.any { it.startsWith("ann:LilyPad/trash/") && it.endsWith("Notes-test/Projects/Budget notes.md") })
        assertEquals("nothing of it into Notes", notes, under("Notes"))
    }

    @Test fun changesLeftAtSignOutAreSentFirstToo() {
        onOldDefault()
        signInAndSync()
        cloud.offline = true
        library.create("", "Draft", "a draft")
        testApp.pond.signOut {}
        settle()
        asLeftByBeta7()
        startBeta8()
        cloud.offline = false
        signIn()
        assertEquals("Notes-test", Prefs.folder(testApp))
        round()
        assertEquals("a draft", server.text("ann:Notes-test/Draft.md"))
        assertEquals("Notes", Prefs.folder(testApp))
    }

    @Test fun aChosenFolderIsKept() {
        onOldDefault()
        signInAndSync()
        // Chosen: written down. The former default stays writable, as it was.
        prefs(testApp).edit().remove("allow_write").remove("beta8").commit()
        startBeta8()
        assertEquals("Notes-test", Prefs.folder(testApp))
        assertTrue(library.writable)

        prefs(testApp).edit().putString("folder", "Work/Notes").remove("allow_write").remove("beta8").commit()
        startBeta8()
        assertEquals("Work/Notes", Prefs.folder(testApp))
        assertFalse(library.writable)
    }

    @Test fun theSettingsKeepTheFolderWhileSomethingIsNotSent() {
        signInAndSync()
        cloud.offline = true
        library.create("", "Draft")
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        fun find(view: View, test: (View) -> Boolean): View? =
            if (test(view)) view else (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it), test) } }
        var card: View? = find(screen.window.decorView) { it is android.widget.TextView && it.text.toString() == "Notes" }
        while (card != null && !card.hasOnClickListeners()) card = card.parent as? View
        card!!.performClick()
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        (find(dialog.window!!.decorView) { it is EditText } as EditText).setText("Work")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertEquals("Notes", Prefs.folder(testApp))
        assertEquals("", library.text("Draft.md"))
    }
}
