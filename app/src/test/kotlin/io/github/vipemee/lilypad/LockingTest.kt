package io.github.vipemee.lilypad

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import io.github.vipemee.lilypad.core.LockBook
import io.github.vipemee.lilypad.core.Marker
import io.github.vipemee.lilypad.core.RecoveryKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.IOException

/** Encrypted folders in the app, up to the server in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class LockingTest {
    private val library get() = testApp.library
    private val server get() = testApp.server
    private val note = "Projects/Budget notes.md"

    private fun every(view: View): List<View> =
        listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { every(g.getChildAt(it)) } } ?: emptyList())

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun said() = every(dialog().window!!.decorView).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
    private fun yes() {
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
    }

    private fun screen() = Robolectric.buildActivity(MainActivity::class.java).setup().get().also { settle() }
    private fun row(screen: MainActivity, name: String) = screen.adapter.rows.map { it() }.first { texts(it).first() == name }
    private fun marks(view: View) = every(view).mapNotNull { it.contentDescription?.toString() }

    private fun press(screen: MainActivity, name: String, choice: String) {
        row(screen, name).performLongClick()
        idle()
        val list = dialog().listView
        val at = (0 until list.count).first { list.adapter.getItem(it).toString() == choice }
        list.performItemClick(list.getChildAt(at), at, at.toLong())
        idle()
    }

    private fun stored(folder: String) = server.files.keys.filter { it.startsWith("ann:Notes/$folder/") }.map { it.removePrefix("ann:Notes/$folder/") }

    /** Names and contents: nothing of [folder] can be read outside the trash. */
    private fun assertSealed(folder: String, vararg words: String) {
        val names = stored(folder)
        assertTrue(names.toString(), Marker.NAME in names && names.size > 1)
        assertTrue(names.toString(), names.filter { it != Marker.NAME }.all { path -> path.split('/').all { it.endsWith(".lilypad") } })
        for ((path, data) in server.files) if ("/trash/" !in path) for (w in words) {
            assertFalse("$path tells $w", w in path || w in String(data, Charsets.ISO_8859_1))
        }
    }

    private fun lockProjects() {
        library.lock("Projects")
        sync()
        sync()
    }

    @Test fun aFolderIsEncryptedAndDecryptedByALongPress() {
        signInAndSync()
        val before = library.files().filter { it.startsWith("Projects/") }.associateWith { library.text(it) }
        testApp.marks.pin(note, true)
        sync()
        assertTrue(server.text("ann:LilyPad/state.json")!!.contains("Budget notes"))

        val screen = screen()
        press(screen, "Projects", "Encrypt the folder")
        assertTrue(said().toString(), said().any { "recovery key" in it })
        yes()
        val key = testApp.locks!!.recoveryKeys().single()
        assertTrue("shown at once", key in said())
        dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        idle()
        val clip = screen.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(key, clip.getItemAt(0).text.toString())
        assertTrue("not in the preview", clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertTrue("still on screen", dialog().isShowing && key in said())
        assertFalse("copied is not written down", testApp.locks!!.noted)
        dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        settle()
        sync()
        assertSealed("Projects", "Budget")
        assertEquals(before, library.files().filter { it.startsWith("Projects/") }.associateWith { library.text(it) })
        assertEquals(setOf(note), testApp.marks.pins)
        assertNull(library.problem)
        assertEquals(0, library.stopped)
        assertEquals(listOf("Encrypted folder"), marks(row(screen, "Projects")))
        assertTrue("until it is written down", texts(screen.window.decorView).any { "recovery key is not written down" in it })
        screen.showRecoveryKey()
        yes()
        assertTrue(texts(screen.window.decorView).none { "recovery key" in it })

        // An edit, a new note and a picture, as anywhere else.
        val opened = library.open(note)!!
        library.save(note, "edited secretly".toByteArray(), opened)
        assertEquals("Projects/new.md", library.create("Projects", "new", "new and hidden"))
        assertNull("its encrypted name would be too long", library.create("Projects", "n".repeat(180)))
        assertNotNull(library.create("", "n".repeat(180)))
        sync()
        assertEquals(0, library.journal!!.pending)
        assertSealed("Projects", "secretly", "new and hidden")

        // The keys stay through a sign-out.
        testApp.pond.signOut {}
        repeat(50) { if (testApp.pond.account != null) { Thread.sleep(20); idle() } }
        signInAndSync()
        assertEquals("edited secretly", library.text(note))

        press(screen(), "Projects", "Decrypt the folder")
        yes()
        sync()
        assertEquals("edited secretly", server.text("ann:Notes/$note"))
        assertTrue(stored("Projects").none { it.endsWith(".lilypad") })
        assertEquals("edited secretly", library.text(note))
        assertFalse(library.isLocked("Projects"))
        assertTrue(testApp.cloud.writes.none { it.startsWith("delete ann:Notes") || it.startsWith("delete Notes") })
    }

    @Test fun nothingIsSentWhenTheKeysCannotBeRead() {
        signInAndSync()
        lockProjects()
        val name = testApp.secrets.keys.single()
        library.create("Projects", "later", "not in plain text")
        // As after a start where the phone's key store fails.
        testApp.forgetLocks()
        testApp.brokenSecrets = true
        testApp.cloud.writes.clear()
        sync()
        assertEquals(emptyList<String>(), testApp.cloud.writes.toList())
        assertTrue(library.problem!!, "keys" in library.problem!!)
        testApp.brokenSecrets = false
        sync()
        assertEquals(setOf(name), testApp.secrets.keys)
        assertSealed("Projects", "plain text")
    }

    @Test fun aFolderLockedElsewhereAsksForTheKey() {
        signInAndSync()
        val kept = library.text(note)
        // The other phone.
        val other = LockBook(null) {}
        other.lock("Notes/Projects")
        val there = io.github.vipemee.lilypad.core.LockedNotes(CloudNotes(testApp.cloud, "Notes"), "Notes", other)
        there.list("Projects").filter { it.isFolder }.forEach { there.list("Projects/${it.name}") }

        val opened = library.open(note)!!
        library.save(note, "typed before knowing".toByteArray(), opened)
        sync()
        assertEquals("no question about deletions", 0, library.stopped)
        val screen = screen()
        assertEquals(listOf("Encrypted folder: this phone needs the recovery key"), marks(row(screen, "Projects")))
        assertSealed("Projects", "before knowing")
        assertEquals("what was typed waits", 1, library.journal!!.pending)

        fun type(text: String) {
            row(screen, "Projects").performClick()
            idle()
            every(dialog().window!!.decorView).filterIsInstance<EditText>().first().setText(text)
            yes()
            settle()
        }
        type("ABCD")
        type(RecoveryKey.show(ByteArray(32) { 9 }))
        assertTrue(library.isAway("Projects"))
        type(other.recoveryKeys().single().lowercase())
        sync()
        sync()
        assertFalse(library.isAway("Projects"))
        assertEquals("typed before knowing", library.text(note))
        assertEquals("typed before knowing", String(there.get(note)))
        assertTrue("the former text is kept", library.versions.list(note).any { String(it.file.readBytes()) == kept })
    }

    @Test fun theTrashOfAnEncryptedFolderIsReadAndGoesBackEncrypted() {
        signInAndSync()
        lockProjects()
        val text = library.text(note)!!
        server.files.keys.filter { "/trash/" in it }.forEach { server.files.remove(it) } // emptied by the user
        library.delete(note)
        sync()
        assertFalse(library.isFile(note))
        fun trash(): List<Trashed> {
            var got: List<Trashed>? = null
            library.trash { got = it.getOrThrow() }
            settle()
            return got!!
        }
        val file = trash().single()
        assertEquals("Notes/$note", file.original)
        fun restore(file: Trashed) {
            var result: Result<String>? = null
            library.restore(file) { result = it }
            settle()
            settle()
            assertEquals(note, result!!.getOrThrow())
        }
        restore(file)
        assertEquals(text, library.text(note))
        assertSealed("Projects", "Budget")

        // The whole folder goes; a note of it comes back, still encrypted.
        library.deleteFolder("Projects")
        sync()
        sync()
        assertTrue(stored("Projects").isEmpty())
        restore(trash().first { it.original == "Notes/$note" })
        assertSealed("Projects", "Budget")
        assertEquals(text, library.text(note))
    }

    /** Else the second one would go back under another name, and an encrypted name would not be read. */
    @Test fun whatIsDeletedTwiceWithinASecondKeepsItsNameInTheTrash() {
        signInAndSync()
        val notes = CloudNotes(testApp.cloud, "Notes")
        for (text in listOf("one", "two", "three", "four")) {
            notes.put("Same.md", text.toByteArray(), null)
            notes.trash("Same.md")
        }
        val same = trashed(testApp.cloud).filter { "Same" in it.original }
        assertEquals(List(4) { "Notes/Same.md" }, same.map { it.original })
        assertEquals(setOf("one", "two", "three", "four"), same.map { String(testApp.cloud.get(it.path)) }.toSet())
    }

    @Test fun anEncryptedFolderIsRenamedButStaysAtTheTop() {
        signInAndSync()
        lockProjects()
        assertNull(library.moveFolder("Projects", "Kitchen", "Projects"))
        assertEquals("Plans", library.moveFolder("Projects", "", "Plans"))
        library.create("Plans", "more", "more secrets")
        sync()
        sync()
        assertSealed("Plans", "Budget", "secrets")
        assertTrue(stored("Projects").isEmpty())
        assertEquals(setOf("Plans"), testApp.locks!!.locked("Notes"))
        // Into it, a note is encrypted.
        assertEquals("Plans/Welcome.md", library.move("Welcome.md", "Plans", "Welcome.md"))
        sync()
        assertNull(server.text("ann:Notes/Welcome.md"))
        assertSealed("Plans", "Welcome")
        sync()
        assertNotNull(library.text("Plans/Welcome.md"))

        val screen = screen()
        screen.moveNote("Plans/more.md") {}
        idle()
        dialog().listView.let { it.performItemClick(it.getChildAt(0), 0, 0) }
        idle()
        assertTrue(said().toString(), said().any { "Murena will be able to read it" in it })
        assertTrue(library.isFile("Plans/more.md"))
        yes()
        sync()
        assertEquals("more secrets", server.text("ann:Notes/more.md"))
    }

    @Test fun aComputerIsPairedOnlyOnceTheCodesWereCompared() {
        signInAndSync()
        lockProjects()
        val pc = JSONObject(File("../core/src/test/resources/bridge/vectors.json").readText()).getJSONObject("computer")
        fun open(link: String) = Robolectric.buildActivity(PairActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.parse(link))).setup().get()
        assertTrue(texts(open("lilypad://computer?v=1&id=zz").window.decorView).any { "could not be read" in it })

        val screen = open(pc.getString("link"))
        val shown = texts(screen.window.decorView)
        assertTrue(shown.toString(), pc.getString("code").chunked(3).joinToString(" ") in shown && shown.any { "Office PC" in it })
        sync()
        assertTrue(testApp.locks!!.computers.isEmpty())
        val file = "ann:LilyPad/bridges/${pc.getString("id")}.json"
        assertNull(server.files[file])
        every(screen.window.decorView).filterIsInstance<Button>().first { it.text.toString() == "The code is the same" }.performClick()
        settle()
        sync()
        val first = server.text(file)!!
        assertFalse("Projects" in first)
        sync()
        assertEquals("said once", first, server.text(file))
        library.lock("Kitchen")
        sync()
        assertFalse("and again when something changes", first == server.text(file))

        val computers = Robolectric.buildActivity(ComputersActivity::class.java).setup().get()
        assertTrue("Office PC" in texts(computers.window.decorView))
        testApp.locks!!.unpair(pc.getString("id"))
        sync()
        assertTrue(testApp.locks!!.computers.isEmpty() && !testApp.locks!!.untold)
    }

    @Test fun offlineNothingIsLostAndItGoesOnLater() {
        signInAndSync()
        testApp.cloud.offline = true
        library.lock("Projects")
        library.create("Projects", "offline", "written offline")
        sync()
        assertNotNull(library.problem)
        testApp.cloud.offline = false
        var n = 0
        testApp.cloud.trouble = { if (++n == 9) IOException("cut") else null }
        sync()
        testApp.cloud.trouble = null
        sync()
        sync()
        assertSealed("Projects", "Budget", "offline")
        assertEquals("written offline", library.text("Projects/offline.md"))
        assertNotNull(library.text(note))
    }
}
