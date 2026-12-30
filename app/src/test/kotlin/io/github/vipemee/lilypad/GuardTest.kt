package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.TooLarge
import io.github.vipemee.pond.Confinement
import io.github.vipemee.pond.MurenaCloud
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** What may leave the phone, checked with the real client. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class GuardTest {
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val trusting = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        .let { OkHttpClient.Builder().sslSocketFactory(it.sslSocketFactory(), it.trustManager).build() }
    private val sent = ArrayList<String>()
    private val server = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                sent.add("${request.method} ${request.path!!.substringAfter("files/ann/")}")
                return MockResponse().setResponseCode(if (request.method == "GET") 200 else 201).setBody("content")
            }
        }
        start()
    }

    @After fun close() = server.shutdown()

    private fun guard(max: Long = 1000) =
        Guard(Prefs.ROOT, { Prefs.folder(testApp).takeIf { Prefs.writable(testApp) } }, { max })

    /** As the app connects, confinement and guard. */
    private fun cloud(max: Long = 1000) = MurenaCloud(
        "https://localhost:${server.port}", "ann", "secret",
        Confinement(testApp.host.rootFolder, { emptyList() }) { testApp.host.otherFolders }, { 5000L }, "test",
        Guard.client(guard(max), trusting),
    ).apply { knownUserId = "ann" }

    /** The guard alone, as if the confinement let everything through. */
    private fun ask(method: String, path: String, destination: String? = null) {
        val base = "https://localhost:${server.port}/remote.php/dav/files/ann/"
        val request = Request.Builder().url(base + path).method(method, if (method == "PUT" || method == "POST" || method == "PROPPATCH") okhttp3.RequestBody.create(null, "x") else null)
        destination?.let { request.header("Destination", base + it).header("Overwrite", "F") }
        Guard.client(guard(), trusting).newCall(request.build()).execute().close()
    }

    private fun refused(method: String, path: String, destination: String? = null) {
        val e = assertThrows("$method $path", IOException::class.java) { ask(method, path, destination) }
        assertEquals("refused: $method", e.message)
    }

    @Test fun onlyTheDefaultFolderIsWrittenAtFirst() {
        assertTrue(Prefs.writable(testApp))
        cloud().put("Notes/a.md", ByteArray(1))
        Prefs.setFolder(testApp, "Journal2")
        assertFalse(Prefs.writable(testApp))
        val cloud = cloud()
        for (path in listOf("Journal2", "Notes/a.md", "Notes/sub/b.md")) {
            assertThrows(SecurityException::class.java) { cloud.put(path, ByteArray(1)) }
            assertThrows(SecurityException::class.java) { cloud.putIf(path, ByteArray(1), "tag") }
            assertThrows(SecurityException::class.java) { cloud.mkdir(path) }
            assertThrows(SecurityException::class.java) { cloud.delete(path) }
            assertThrows(SecurityException::class.java) { cloud.move(path, "LilyPad/x") }
            assertThrows(SecurityException::class.java) { cloud.move("LilyPad/x", path) }
            refused("PUT", path)
            refused("MKCOL", path)
            refused("DELETE", path)
            refused("MOVE", path, "LilyPad/x")
            refused("MOVE", "LilyPad/x", path)
        }
        assertEquals(listOf("PUT Notes/a.md"), sent)
    }

    @Test fun writingIsAllowedForOneFolderAndForgottenWithIt() {
        Prefs.setFolder(testApp, "Journal2")
        Prefs.allowWrite(testApp, true)
        assertTrue(Prefs.writable(testApp))
        cloud().put("Journal2/a.md", ByteArray(1))
        Prefs.setFolder(testApp, "Documents/Other")
        assertFalse(Prefs.writable(testApp))
        Prefs.setFolder(testApp, "Journal2")
        assertFalse("back to it, the permission is not back", Prefs.writable(testApp))
    }

    @Test fun nothingIsDeletedInTheNotesNorInTheTrash() {
        refused("DELETE", "Notes/a.md")
        refused("DELETE", "Notes")
        refused("DELETE", "LilyPad")
        refused("DELETE", "LilyPad/trash")
        refused("DELETE", "LilyPad/trash/20260101-000000/Notes/a.md")
        refused("DELETE", "Documents/x")
        refused("PUT", "Documents/x")
        refused("PUT", "Notes/../Documents/x")
        refused("PROPPATCH", "Notes/a.md")
        refused("COPY", "Notes/a.md", "LilyPad/x")
        refused("MOVE", "Notes/a.md", "Documents/x")
        assertTrue(sent.isEmpty())
        // What groups need.
        ask("DELETE", "LilyPad/0123456789abcdef0123456789abcdef/keypackages/x.bin")
        ask("MOVE", "Notes/a.md", "LilyPad/trash/a.md")
        assertEquals(2, sent.size)
    }

    @Test fun aReceivedGroupFolderOnlyGoesIntoTheAppsFolder() {
        val group = "0123456789abcdef0123456789abcdef"
        refused("MOVE", group, "Documents/$group")
        refused("MOVE", group, "LilyPad/trash")
        refused("MOVE", group, "LilyPad/${"f".repeat(32)}")
        refused("MOVE", group, "Notes/$group")
        refused("MOVE", "$group/mls", "LilyPad/$group")
        refused("MOVE", "Photos", "LilyPad/$group")
        refused("MOVE", "LilyPad/$group", group)
        assertTrue(sent.isEmpty())
        ask("MOVE", group, "LilyPad/$group")
        ask("MOVE", "$group (2)", "LilyPad/$group")
        assertEquals(2, sent.size)
    }

    /** A member's group folder is first at the root of their files, outside the app's folder. */
    @Test fun aMemberCanWriteInTheGroupFolderSharedWithThem() {
        val group = "0123456789abcdef0123456789abcdef"
        val cloud = MurenaCloud(
            "https://localhost:${server.port}", "ann", "secret",
            Confinement(testApp.host.rootFolder, { listOf(group, "Shared/$group (2)") }) { testApp.host.otherFolders }, { 5000L }, "test",
            Guard.client(guard(), trusting),
        ).apply { knownUserId = "ann" }
        cloud.put("$group/keypackages/a.bin", ByteArray(1))
        cloud.mkdir("$group/objects")
        cloud.delete("$group/keypackages/a.bin")
        cloud.put("Shared/$group (2)/keypackages/a.bin", ByteArray(1))
        assertEquals(4, sent.size)
        // The folder itself is its owner's.
        assertThrows(IOException::class.java) { cloud.delete(group) }
        assertThrows(SecurityException::class.java) { cloud.put("fedcba9876543210fedcba9876543210/a", ByteArray(1)) }
        assertEquals(4, sent.size)
    }

    @Test fun aMoveNeverOverwrites() {
        val base = "https://localhost:${server.port}/remote.php/dav/files/ann/"
        val request = Request.Builder().url(base + "Notes/a.md").method("MOVE", null).header("Destination", base + "Notes/b.md")
        assertThrows(IOException::class.java) { Guard.client(guard(), trusting).newCall(request.build()).execute() }
        assertTrue(sent.isEmpty())
    }

    @Test fun readingWorksAndATooBigFileIsRefused() {
        assertEquals("content", String(cloud().get("Notes/a b.md")))
        assertEquals("GET Notes/a%20b.md", sent.single())
        assertThrows(TooLarge::class.java) { cloud(3).get("Notes/a.md") }
    }

    @Test fun onlyPlainFolderNamesBesideTheAppsOwnAreAccepted() {
        assertEquals("Notes", Prefs.cleanFolder(" /Notes/ "))
        assertEquals("Documents/My notes", Prefs.cleanFolder("Documents/My notes"))
        for (bad in listOf("", "/", "..", "a/../b", "LilyPad", "lilypad/x", ".hidden", "a//b")) {
            assertEquals(bad, null, Prefs.cleanFolder(bad))
        }
    }

    @Test fun theJournalNamesNoFile() {
        AppLog.clear()
        AppLog.http("GET Notes/secret plan.md -> 404")
        AppLog.error("sync", SecurityException("refused: outside the app's folders (Notes/secret plan.md)"))
        AppLog.error("sync", IOException("list: HTTP 500"))
        val journal = AppLog.text()
        assertTrue(journal, "secret" !in journal)
        assertTrue(journal, "GET -> 404" in journal && "list: HTTP 500" in journal && "SecurityException" in journal)
    }
}
