package io.github.vipemee.lilypad

import android.content.Intent
import io.github.vipemee.pond.Cloud
import io.github.vipemee.pond.Confinement
import io.github.vipemee.pond.LoginFlow
import io.github.vipemee.pond.Pond
import io.github.vipemee.pond.ui.GroupsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Group management of pond-kit as this app plugs into it, with two accounts. No folder is shared yet. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class GroupsTest {
    private val server get() = testApp.server

    private fun bob(): Pond {
        val cloud = FakeCloud(server, "bob")
        val host = object : Host(testApp, MemoryStorage()) {
            override fun connect(account: LoginFlow.Account, guard: Confinement): Cloud = cloud.also { it.guard = guard }
        }
        host.pond.signedIn(LoginFlow.Account("https://localhost:1", "bob", "secret"))
        idle()
        return host.pond
    }

    private fun <T> Pond.now(work: Pond.Session.() -> T): T {
        var result: Result<T>? = null
        run(work) { result = it }
        val until = System.currentTimeMillis() + 10_000
        while (result == null && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            idle()
        }
        return result!!.getOrThrow()
    }

    private fun Pond.round() {
        var done = false
        sync { error -> assertNull(error); done = true }
        val until = System.currentTimeMillis() + 10_000
        while (!done && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            idle()
        }
        assertTrue(done)
    }

    @Test fun createInviteJoinVerifyExcludeAndDelete() {
        signInAndSync()
        val notes = server.files.filterKeys { it.startsWith("ann:Notes-test/") }.toMap()
        val ann = testApp.pond
        val bob = bob()

        val id = ann.now { create("Family") }
        assertTrue(server.files.containsKey("ann:LilyPad/$id/config.bin"))
        ann.now { invite(id, "bob") }
        val invitation = bob.now { invitations() }.single()
        assertEquals("ann", invitation.inviter)
        bob.now { join(invitation) }
        ann.round() // admits
        bob.round() // joins
        assertEquals("Family", bob.views.single().name)
        assertEquals(listOf("ann", "bob"), ann.views.single().members.map { it.account })

        val numbers = ann.now { safetyNumbers(id) }
        assertEquals(numbers, bob.now { safetyNumbers(id) })
        ann.now { confirm(id, numbers) }
        assertEquals(1, ann.views.single().verified.size)

        val member = ann.views.single().members.first { it.account == "bob" }.id
        ann.now { exclude(id, member) }
        assertEquals(1, ann.views.single().members.size)
        assertTrue(server.shares.isEmpty())
        bob.round()
        assertTrue(bob.views.isEmpty())

        ann.now { leave(id) }
        assertTrue(ann.views.isEmpty())
        assertTrue(server.files.keys.none { id in it })
        // Groups never touch the notes.
        assertEquals(notes.keys, server.files.keys.filter { it.startsWith("ann:Notes-test/") }.toSet())
    }

    @Test fun aMemberLeaves() {
        signInAndSync()
        val ann = testApp.pond
        val bob = bob()
        val id = ann.now { create("Family") }
        ann.now { invite(id, "bob") }
        bob.now { join(invitations().single()) }
        ann.round()
        bob.round()
        bob.now { leave(id) }
        assertTrue(bob.views.isEmpty())
        assertTrue(server.files.containsKey("ann:LilyPad/$id/config.bin"))
    }

    @Test fun theGroupsScreenOpensFromTheMenu() {
        signInAndSync()
        testApp.pond.now { create("Family") }
        val screen = Robolectric.buildActivity(GroupsActivity::class.java).setup().get()
        settle()
        assertTrue(texts(screen.findViewById(android.R.id.content)).toString(), "Family" in texts(screen.findViewById(android.R.id.content)))
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        main.onOptionsItemSelected(org.robolectric.fakes.RoboMenuItem(8))
        assertEquals(Intent(main, GroupsActivity::class.java).component, shadowOf(main).nextStartedActivity.component)
    }
}
