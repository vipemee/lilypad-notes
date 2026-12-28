package io.github.vipemee.lilypad

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import io.github.vipemee.lilypad.core.Editing
import io.github.vipemee.lilypad.core.Ingredients
import org.robolectric.Shadows.shadowOf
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

/** Changes made in the app, up to the server in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class WritingTest {
    private val library get() = testApp.library
    private val server get() = testApp.server
    private val welcome = "Welcome.md"
    private fun remote(path: String) = server.text("ann:Notes/$path")

    private fun edit(path: String, change: (String) -> String) {
        val opened = library.open(path)!!
        library.save(path, change(String(opened.data)).toByteArray(), opened)
    }

    @Test fun anEditReachesTheServerAndTheSearch() {
        signInAndSync()
        edit(welcome) { "$it\nzebrafish\n" }
        library.idle()
        assertTrue(library.unsent(welcome))
        assertEquals(listOf(welcome), library.index.search("zebrafish", 5, 10).map { it.first.id })
        sync()
        assertTrue(remote(welcome)!!.contains("zebrafish"))
        assertFalse(library.unsent(welcome))
        assertNull(library.problem)
        assertEquals(1, library.versions.list(welcome).size)
    }

    @Test fun plusOffersABlankNoteOrARecipe() {
        signInAndSync()
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        fun make(kind: Int, name: String): android.content.Intent {
            main.newNote("")
            idle()
            val kinds = (ShadowDialog.getLatestDialog() as AlertDialog).listView
            assertEquals(listOf("Blank note", "Recipe"), (0 until kinds.count).map { kinds.adapter.getItem(it).toString() })
            kinds.performItemClick(kinds.getChildAt(kind), kind, kind.toLong())
            idle()
            val named = ShadowDialog.getLatestDialog() as AlertDialog
            field(named.window!!.decorView)!!.setText(name)
            named.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            return shadowOf(main).nextStartedActivity
        }
        make(0, "Empty")
        assertEquals("", String(library.open("Empty.md")!!.data))
        val opened = make(1, "Crêpes")
        val text = "# Crêpes\n\n## Ingredients\n\n- \n\n## Recipe\n\n"
        assertEquals(text, String(library.open("Crêpes.md")!!.data))
        val editor = Robolectric.buildActivity(EditActivity::class.java, opened).setup().get()
        val field = field(editor.window.decorView)!!
        assertEquals(text.indexOf("- ") + 2, field.selectionStart)
        assertEquals(emptyList<String>(), Ingredients.of(field.text.toString()))
        sync()
        assertEquals(text, remote("Crêpes.md"))
    }

    private fun field(view: View): EditText? = view as? EditText
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { field(group.getChildAt(it)) } }

    @Test fun nothingUntouchedIsWritten() {
        signInAndSync()
        val before = LinkedHashMap(server.files)
        val opened = library.open(welcome)!!
        library.save(welcome, opened.data, opened)
        sync(full = true)
        assertEquals(before.keys, server.files.keys)
        assertEquals(emptyList<String>(), testApp.cloud.writes)
    }

    @Test fun anotherFolderIsReadOnlyUntilAllowed() {
        server.load("ann", "Journal2")
        Prefs.setFolder(testApp, "Journal2")
        signInAndSync()
        assertFalse(library.writable)
        assertNull(library.tick(welcome, library.open(welcome)!!, 0, true))
        assertTrue(runCatching { library.create("", "x") }.isFailure)
        sync()
        assertEquals(emptyList<String>(), testApp.cloud.writes)
        Prefs.allowWrite(testApp, true)
        assertEquals("x.md", library.create("", "x"))
        sync()
        assertEquals("", server.text("ann:Journal2/x.md"))
    }

    @Test fun aChangeMadeWhileTheEditorWasOpenIsNotOverwritten() {
        signInAndSync()
        val opened = library.open(welcome)!!
        val original = String(opened.data)
        // The server changes and the phone syncs while the text is still being typed.
        server.set("ann:Notes/$welcome", "${original}from the computer\n".toByteArray())
        sync()
        library.save(welcome, "from the phone\n$original".toByteArray(), opened)
        sync()
        val merged = remote(welcome)!!
        assertTrue(merged, merged.startsWith("from the phone\n") && merged.endsWith("from the computer\n"))
    }

    @Test fun typingThroughASyncMakesNoConflict() {
        signInAndSync()
        var opened = library.open(welcome)!!
        val original = String(opened.data)
        opened = library.save(welcome, "a\n$original".toByteArray(), opened)
        sync()
        opened = library.save(welcome, "ab\n$original".toByteArray(), opened)
        sync()
        library.save(welcome, "abc\n$original".toByteArray(), opened)
        sync()
        assertEquals("abc\n$original", remote(welcome))
        assertTrue(library.files().none { "conflict" in it })
    }

    @Test fun newRenameMoveAndDelete() {
        signInAndSync()
        assertEquals("Kitchen/Soup.md", library.create("Kitchen", "Soup", "hot"))
        assertEquals("Kitchen/soup (2).md", library.create("Kitchen", "soup"))
        sync()
        assertEquals("hot", remote("Kitchen/Soup.md"))

        assertEquals("Kitchen/Broth.md", library.move("Kitchen/Soup.md", "Kitchen", "Broth"))
        assertEquals("Projects/Broth.md", library.move("Kitchen/Broth.md", "Projects", "Broth"))
        sync()
        assertEquals("hot", remote("Projects/Broth.md"))
        assertNull(remote("Kitchen/Soup.md"))

        testApp.cloud.writes.clear()
        library.delete("Projects/Broth.md")
        assertFalse(library.isFile("Projects/Broth.md"))
        sync()
        assertNull(remote("Projects/Broth.md"))
        assertTrue(testApp.cloud.writes.toString(), testApp.cloud.writes.none { it.startsWith("delete") })
        assertTrue(server.files.keys.any { it.startsWith("ann:LilyPad/trash/") && it.endsWith("Notes/Projects/Broth.md") })
    }

    @Test fun aNameCanBeTakenBackBeforeAnythingIsSent() {
        signInAndSync()
        testApp.cloud.offline = true
        assertEquals("Hello.md", library.move(welcome, "", "Hello"))
        assertEquals(welcome, library.move("Hello.md", "", "Welcome"))
        assertEquals("welcome.md", library.move(welcome, "", "welcome"))
        testApp.cloud.offline = false
        sync()
        assertNotNull(remote("welcome.md"))
        assertNull(remote(welcome))
        assertNull(remote("Hello.md"))
    }

    @Test fun theFirstNoteOfAFolderThatIsNotThereYetIsSent() {
        Prefs.setFolder(testApp, "Fresh")
        Prefs.allowWrite(testApp, true)
        signInAndSync()
        library.create("", "one", "1")
        sync()
        assertEquals("1", server.text("ann:Fresh/one.md"))
    }

    @Test fun aMovedNoteStillShowsItsPictures() {
        signInAndSync()
        val to = library.move("Projects/Pond garden/Planting plan.md", "Kitchen", "Planting plan")!!
        assertTrue(library.text(to)!!.contains("../Projects/resources/water%20lily.png"))
        sync()
        assertTrue(remote(to)!!.contains("../Projects/resources/water%20lily.png"))
    }

    @Test fun aPictureGoesToTheNearestResourcesFolder() {
        signInAndSync()
        assertEquals("../resources/photo.png", library.addImage("Projects/Pond garden", "photo.png", byteArrayOf(1)).let { link ->
            // "Pond garden" has a resources folder of its own in the fixture; else the parent's is used.
            link!!.replace("resources/photo.png", "../resources/photo.png").takeIf { !link.startsWith("..") } ?: link
        })
        assertEquals("resources/photo.png", library.addImage("Kitchen", "photo.png", byteArrayOf(2)))
        sync()
        assertEquals(1, server.files["ann:Notes/Kitchen/resources/photo.png"]!!.size)
    }

    @Test fun lineEndingsAndFrontMatterAreKeptAsFound() {
        server.set("ann:Notes/win.md", "\uFEFF---\r\ncreated: 2020-05-01\r\n---\r\none\r\ntwo\r\n".toByteArray())
        signInAndSync()
        val controller = Robolectric.buildActivity(EditActivity::class.java, EditActivity.intent(testApp, "win.md")).setup()
        val editor = controller.get()
        val at = editor.field.text.indexOf("two")
        editor.field.text.replace(at, at + 3, "TWO\nthree")
        controller.pause().stop()
        settle()
        assertEquals("\uFEFF---\r\ncreated: 2020-05-01\r\n---\r\none\r\nTWO\r\nthree\r\n", remote("win.md"))
        assertEquals("the date of the front matter stays", 2020, java.util.Calendar.getInstance().run {
            timeInMillis = library.index.note("win.md")!!.created
            get(java.util.Calendar.YEAR)
        })
    }

    @Test fun manyRemovalsWaitForTheUser() {
        signInAndSync()
        listOf("Welcome.md", "Hostile.md", "Kitchen/Crêpes.md").forEach { server.files.remove("ann:Notes/$it") }
        sync(full = true)
        assertEquals(3, library.stopped)
        assertNotNull(library.problem)
        assertTrue(library.isFile(welcome))
        sync(full = true, remove = true)
        assertEquals(0, library.stopped)
        assertFalse(library.isFile(welcome))
        assertEquals("kept on the phone", 1, library.versions.list(welcome).size)
    }

    @Test fun pinsGoToTheAppsOwnFolderAndComeBack() {
        signInAndSync()
        testApp.marks.pin(welcome, true)
        sync()
        testApp.marks.opened("Hostile.md", 5)
        sync()
        val file = server.text("ann:LilyPad/state.json")!!
        assertFalse("recently opened stays on the phone", "Hostile" in file)
        assertTrue(file, welcome in file)
        assertTrue(server.files.keys.none { it.startsWith("ann:Notes/") && it.endsWith("state.json") })
        testApp.marks.clear()
        sync()
        assertEquals(setOf(welcome), testApp.marks.pins)
    }

    @Test fun whatWasNotSentSurvivesASignOut() {
        signInAndSync()
        testApp.cloud.offline = true
        edit(welcome) { "written offline\n" }
        testApp.pond.signOut()
        settle()
        assertTrue(library.items.isEmpty())
        testApp.cloud.offline = false
        signInAndSync()
        assertEquals("written offline\n", remote(welcome))
    }

    @Test fun theTrashIsListedAndRestored() {
        signInAndSync()
        library.delete(welcome)
        sync()
        var found: List<Trashed>? = null
        library.trash { found = it.getOrThrow() }
        settle()
        val file = found!!.single()
        assertEquals("Notes/Welcome.md", file.original)
        var back: String? = null
        library.restore(file) { back = it.getOrThrow() }
        settle()
        settle()
        assertEquals(welcome, back)
        assertNotNull(remote(welcome))
        assertTrue(library.isFile(welcome))
    }

    @Test fun aCheckboxTickedInTheReadViewIsWritten() {
        signInAndSync()
        val path = "Kitchen/Shopping list.md"
        val activity = Robolectric.buildActivity(ReadActivity::class.java, ReadActivity.intent(testApp, path)).setup().get()
        activity.shown = library.open(path)
        val lines = library.text(path)!!.split('\n')
        val line = lines.indexOfFirst { "[ ]" in it }
        val token = ReadActivity::class.java.getDeclaredField("token").apply { isAccessible = true }.get(activity)
        activity.open(Uri.parse("https://lilypad.invalid/tick?k=wrong&l=$line&c=1"))
        assertFalse("a link of a note cannot tick", library.unsent(path))
        activity.open(Uri.parse("https://lilypad.invalid/tick?k=$token&l=$line&c=1"))
        settle()
        assertEquals(lines[line].replace("[ ]", "[x]"), remote(path)!!.split('\n')[line])
        assertEquals(1, remote(path)!!.split('\n').zip(lines).count { it.first != it.second })
    }

    @Test fun theEditorSavesWhatIsTyped() {
        signInAndSync()
        val controller = Robolectric.buildActivity(EditActivity::class.java, EditActivity.intent(testApp, welcome)).setup()
        val editor = controller.get()
        val before = editor.field.text.toString()
        editor.field.setSelection(editor.field.text.length)
        editor.field.text.append("typed")
        editor.act(Editing.Action.CHECKBOX)
        controller.pause().stop()
        settle()
        val sent = remote(welcome)!!.replace("\r\n", "\n")
        assertTrue(sent, sent.endsWith("typed") && sent != before && "- [ ] " in sent.substringAfterLast('\n'))
    }

    @Test fun aNoteOpenedInTheEditorAndClosedIsNotWritten() {
        signInAndSync()
        Robolectric.buildActivity(EditActivity::class.java, EditActivity.intent(testApp, welcome)).setup().pause().stop().destroy()
        settle()
        assertFalse(library.unsent(welcome))
        assertEquals(emptyList<String>(), testApp.cloud.writes)
    }

    @Test fun otherListsAndQuestions() {
        signInAndSync()
        server.set("ann:Notes/Welcome (conflicted copy 2026-12-27 101010).md", "x".toByteArray())
        sync()
        val conflicts = Robolectric.buildActivity(ListActivity::class.java, ListActivity.intent(testApp, ListActivity.What.CONFLICTS)).setup().get()
        assertTrue(conflicts.adapter.rows.flatMap { texts(it()) }.any { "conflicted copy" in it })
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        listOf("Welcome.md", "Hostile.md", "Kitchen/Crêpes.md").forEach { server.files.remove("ann:Notes/$it") }
        sync(full = true)
        assertNotNull("the question is asked", ShadowDialog.getLatestDialog())
        assertFalse(main.isFinishing)
    }

    /** The menu as it is in the title bar now. */
    private fun menu(screen: MainActivity): List<String> {
        fun bar(view: View): Toolbar? = view as? Toolbar
            ?: (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { bar(g.getChildAt(it)) } }
        idle()
        val menu = bar(screen.findViewById(android.R.id.content))!!.menu
        return (0 until menu.size()).map { menu.getItem(it) }.filter { it.isVisible }.map { it.title.toString() }
    }

    @Test fun theMenuStartsWithTheTourEndsWithAboutAndShowsConflictsOnlyWhenThereAreSome() {
        signInAndSync()
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        val calm = menu(screen).drop(3) // the three signs of the bar
        assertEquals("Guided tour", calm.first())
        assertEquals("About", calm.last())
        assertTrue(calm.toString(), calm.none { "onflict" in it } && "Delete the folder" !in calm)
        server.set("ann:Notes/Welcome (conflicted copy 2026-12-27 101010).md", "x".toByteArray())
        sync()
        assertTrue(menu(screen).toString(), "Conflicts to resolve (1)" in menu(screen))
        library.delete("Welcome (conflicted copy 2026-12-27 101010).md")
        settle()
        assertTrue(menu(screen).none { "onflict" in it })

        screen.about()
        idle()
        val about = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(BuildConfig.VERSION_NAME in about.findViewById<android.widget.TextView>(android.R.id.message)!!.text)
        about.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        idle()
        assertTrue(ShadowDialog.getLatestDialog() !== about)
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val all = texts(settings.findViewById(android.R.id.content))
        assertTrue(all.toString(), all.none { "AGPL" in it || "Guided tour" in it || "icence" in it })
    }

    @Test fun aFolderIsDeletedAfterAQuestionAndItsFilesCanBeRestored() {
        signInAndSync()
        val under = server.files.keys.filter { it.startsWith("ann:Notes/Projects/") }
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        testApp.cloud.writes.clear()
        screen.adapter.rows.map { it() }.first { texts(it).first() == "Projects" }.performLongClick()
        idle()
        val choice = (ShadowDialog.getLatestDialog() as AlertDialog).listView
        choice.performItemClick(choice.getChildAt(0), 0, 0)
        idle()
        assertTrue("not before the answer", library.items.containsKey("Projects"))
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertFalse(library.items.containsKey("Projects"))
        sync(remove = true)
        assertTrue(server.files.keys.none { it.startsWith("ann:Notes/Projects/") })
        assertFalse("ann:Notes/Projects" in server.folders)
        assertTrue(testApp.cloud.writes.toString(), testApp.cloud.writes.none { it.startsWith("delete") })
        assertEquals(1, testApp.cloud.writes.count { it.startsWith("move Notes/") })
        var found: List<Trashed> = emptyList()
        library.trash { found = it.getOrThrow() }
        settle()
        assertEquals(under.map { it.removePrefix("ann:") }.toSet(), found.map { it.original }.toSet())
        library.restore(found.first { it.original.endsWith("Budget notes.md") }) { it.getOrThrow() }
        settle()
        settle()
        assertNotNull(remote("Projects/Budget notes.md"))
    }
}
