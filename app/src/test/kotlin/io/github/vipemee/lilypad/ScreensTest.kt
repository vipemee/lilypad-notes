package io.github.vipemee.lilypad

import io.github.vipemee.pond.ui.GroupsActivity
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import android.net.Uri
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class ScreensTest {
    private fun rows(adapter: Rows): List<View> = adapter.rows.map { it() }
    private fun shown(adapter: Rows) = rows(adapter).flatMap { texts(it) }

    private fun main() = Robolectric.buildActivity(MainActivity::class.java).setup().get().also { settle() }

    @Test fun signedOutTheNotesScreenOffersToSignIn() {
        assertTrue(shown(main().adapter).any { "Sign in" in it })
    }

    @Test fun theSignsUnderTheBarSayAccountAndGroup() {
        fun signs(view: View): List<View> =
            listOfNotNull(view.takeIf { it is ImageView && it.contentDescription != null }) +
                ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { signs(g.getChildAt(it)) } } ?: emptyList())
        fun said(activity: MainActivity) = signs(activity.findViewById<FrameLayout>(android.R.id.content)).map { it.contentDescription.toString() }
            .filter { "Murena" in it || "group" in it }

        val out = main()
        assertEquals(listOf("Not connected to Murena", "In no group"), said(out))
        signs(out.findViewById<FrameLayout>(android.R.id.content)).first { it.contentDescription == "Not connected to Murena" }.performClick()
        assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Murena account: not connected"))

        signInAndSync()
        assertEquals(listOf("Murena account connected", "In no group"), said(main()))
    }

    @Test fun foldersThenCardsThenIntoAFolder() {
        signInAndSync()
        val activity = main()
        var all = shown(activity.adapter)
        assertTrue(all.toString(), all.indexOf("Kitchen") < all.indexOf("Projects") && all.indexOf("Projects") < all.indexOf("Welcome"))
        rows(activity.adapter).first { "Kitchen" in texts(it) }.performClick()
        all = shown(activity.adapter)
        assertTrue(all.toString(), "Shopping list" in all && "\u2610 flour\n\u2610 eggs" in all && "Welcome" !in all)

        testApp.marks.pin("Kitchen/Shopping list.md", true)
        testApp.marks.compact = true
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue("Welcome" in shown(activity.adapter))
    }

    @Test fun searchShowsExtractsAndOpensAtTheMatch() {
        signInAndSync()
        val activity = Robolectric.buildActivity(SearchActivity::class.java).setup().get()
        fun find(view: View): EditText? = if (view is EditText) view else (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        find(activity.findViewById<FrameLayout>(android.R.id.content))!!.setText("batter")
        val until = System.currentTimeMillis() + 5000
        while (activity.adapter.rows.isEmpty() && System.currentTimeMillis() < until) {
            Thread.sleep(20)
            idle()
        }
        val row = rows(activity.adapter).single()
        assertTrue(texts(row).toString(), "Crêpes" in texts(row) && texts(row).any { "batter rest" in it })
        row.performClick()
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals("Kitchen/Crêpes.md", opened.getStringExtra(ReadActivity.PATH))
        assertEquals(listOf("batter"), opened.getStringArrayExtra(ReadActivity.WORDS)!!.toList())
    }

    @Test fun linksOfANoteOpenNotesAskBeforeTheWebAndRefuseTheRest() {
        signInAndSync()
        val intent = ReadActivity.intent(testApp, "Projects/Pond garden/Planting plan.md")
        val activity = Robolectric.buildActivity(ReadActivity::class.java, intent).setup().get()
        fun tap(query: String) = activity.open(Uri.parse("https://lilypad.invalid/link?$query"))

        tap("h=" + Uri.encode("../Budget%20notes.md"))
        assertEquals("Projects/Budget notes.md", shadowOf(activity).nextStartedActivity.getStringExtra(ReadActivity.PATH))
        tap("w=" + Uri.encode("Shopping list"))
        assertEquals("Kitchen/Shopping list.md", shadowOf(activity).nextStartedActivity.getStringExtra(ReadActivity.PATH))

        tap("h=" + Uri.encode("../../../etc/hosts"))
        assertNull(shadowOf(activity).nextStartedActivity)
        assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Missing file"))
        tap("h=" + Uri.encode("intent://example"))
        assertNull(shadowOf(activity).nextStartedActivity)

        tap("h=" + Uri.encode("https://example.org/page"))
        assertNull("not before the user agrees", shadowOf(activity).nextStartedActivity)
        assertNotNull(ShadowDialog.getLatestDialog())
        assertTrue("Projects/Pond garden/Planting plan.md" in testApp.marks.opened())
    }

    @Test fun theJournalIsSharedFromTheSettings() {
        AppLog.clear()
        testApp.pond.host.log("state", "invitations: 1 waiting")
        testApp.pond.host.log("state", "invitations: 1 waiting")
        testApp.pond.host.log("state", "invitations: 0 waiting")
        assertEquals("said again only when it changes", 2, AppLog.text().lines().count { "invitations:" in it })
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        fun find(view: View): View? =
            if (view is android.widget.Button && view.text.toString() == "Share the journal") view
            else (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        find(screen.findViewById(android.R.id.content))!!.performClick()
        val asked = shadowOf(screen).nextStartedActivity
        // FileProvider only knows "/" between folders, so it finds no file on Windows.
        if (java.io.File.separatorChar == '\\') {
            val file = java.io.File(screen.cacheDir, "open/${AppLog.fileName()}")
            val e = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                androidx.core.content.FileProvider.getUriForFile(screen, "${screen.packageName}.files", file)
            }
            assertTrue(e.message, "Failed to find configured root" in e.message!!)
            assertTrue("invitations: 0 waiting" in file.readText())
            return
        }
        val chooser = asked ?: throw AssertionError(AppLog.text())
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION") val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        @Suppress("DEPRECATION") val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals(AppLog.text(), java.io.File(screen.cacheDir, "open/${uri.lastPathSegment}").readText())
    }

    @Test fun accountAndGroupsHasTheAccountThenTheGroups() {
        fun open() = Robolectric.buildActivity(GroupsActivity::class.java).setup().get().also { settle() }
        fun content(a: GroupsActivity) = texts(a.findViewById(android.R.id.content))
        assertTrue(content(open()).toString(), content(open()).containsAll(listOf("Account and groups", "Account", "Sign in with Murena")))

        signInAndSync()
        val screen = open()
        val all = content(screen)
        val order = listOf("Account", "Signed in as ann", "Sign out", "Groups", "Create a group").map { all.indexOf(it) }
        assertTrue(all.toString(), order.none { it < 0 } && order == order.sorted())

        fun find(view: View, text: String): View? =
            if (view is android.widget.Button && view.text.toString() == text) view
            else (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it), text) } }
        find(screen.findViewById(android.R.id.content), "Sign out")!!.performClick()
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val message = dialog.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString()
        assertTrue(message, "copy of your notes" in message && "paused" in message)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertNull(testApp.pond.account)
        assertNull("the copy of the notes goes with the account", testApp.library.text("Welcome.md"))
    }

    @Test fun settingsAndTourAreShown() {
        signInAndSync()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().get().let { a ->
            val all = texts(a.findViewById(android.R.id.content))
            assertTrue(all.toString(), "Notes" in all && "Signed in as ann" !in all && "Sign out" !in all)
            // The numbers wait behind "Show advanced settings"; the journal is at hand for when something goes wrong.
            assertTrue(all.toString(), "Show advanced settings" in all && "Requests to the server at once" !in all && "Share the journal" in all && "Clear the journal" !in all)
            fun find(view: View): View? =
                if (view is android.widget.Button && view.text.toString() == "Show advanced settings") view
                else (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            find(a.findViewById(android.R.id.content))!!.performClick()
            val more = texts(a.findViewById(android.R.id.content))
            assertTrue(more.toString(), "Hide advanced settings" in more && "Requests to the server at once" in more && "Clear the journal" in more)
        }
        val tour = Robolectric.buildActivity(TourActivity::class.java).setup().get()
        fun button(text: String, view: View): View? =
            if (view is android.widget.Button && view.text.toString() == text) view
            else (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { button(text, g.getChildAt(it)) } }
        repeat(9) { button("Next", tour.findViewById(android.R.id.content))!!.performClick() }
        button("Start", tour.findViewById(android.R.id.content))!!.performClick()
        assertTrue(tour.isFinishing)
        assertTrue(TourActivity.shown(testApp))
    }

    @Test @Config(qualifiers = "fr") fun inFrench() {
        assertTrue(shown(main().adapter).any { "Connectez-vous" in it })
    }
}
