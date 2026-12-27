package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.TooLarge
import io.github.vipemee.pond.Confinement
import io.github.vipemee.pond.LoginFlow
import io.github.vipemee.pond.MurenaCloud
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Beta 1 never writes, moves or deletes anything on the server: checked with the real client. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class ReadOnlyTest {
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val trusting = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        .let { OkHttpClient.Builder().sslSocketFactory(it.sslSocketFactory(), it.trustManager).build() }
    private val server = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
        start()
    }

    @After fun close() = server.shutdown()

    private fun cloud(max: Long = 1000) = MurenaCloud(
        "https://localhost:${server.port}", "ann", "secret",
        Confinement(testApp.host.rootFolder, { emptyList() }) { testApp.host.otherFolders }, { 5000L }, "test",
        ReadOnly.client({ max }, trusting),
    ).apply { knownUserId = "ann" }

    @Test fun theNotesFolderIsNeverWritten() {
        val cloud = cloud()
        for (path in listOf("Notes-test", "Notes-test/a.md", "Notes-test/sub/b.md")) {
            assertThrows(SecurityException::class.java) { cloud.put(path, ByteArray(1)) }
            assertThrows(SecurityException::class.java) { cloud.putIf(path, ByteArray(1), "tag") }
            assertThrows(SecurityException::class.java) { cloud.mkdir(path) }
            assertThrows(SecurityException::class.java) { cloud.delete(path) }
            assertThrows(SecurityException::class.java) { cloud.share(path, "bob", "") }
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun theFolderSettingIsFollowed() {
        Prefs.setFolder(testApp, "Documents/Notes")
        val cloud = cloud()
        assertThrows(SecurityException::class.java) { cloud.put("Documents/Notes/a.md", ByteArray(1)) }
        assertThrows(SecurityException::class.java) { cloud.delete("Documents") }
        assertThrows(SecurityException::class.java) { cloud.get("Notes-test/a.md") }
        assertThrows(SecurityException::class.java) { cloud.get("Documents/other") }
        assertEquals(0, server.requestCount)
    }

    /** Nothing else is written either: the client itself only lets reads out. */
    @Test fun noWritingRequestLeavesThePhone() {
        val cloud = cloud()
        assertThrows(IOException::class.java) { cloud.put("LilyPad/a", ByteArray(1)) }
        assertThrows(IOException::class.java) { cloud.mkdir("LilyPad") }
        assertThrows(IOException::class.java) { cloud.delete("LilyPad/a") }
        assertEquals(0, server.requestCount)
    }

    @Test fun theAppConnectsThroughTheSameGuards() {
        val real = Host(testApp, MemoryStorage()).connect(
            LoginFlow.Account("https://localhost:${server.port}", "ann", "secret"),
            Confinement("LilyPad", { emptyList() }) { testApp.host.otherFolders },
        ).apply { knownUserId = "ann" }
        val refused = assertThrows(IOException::class.java) { real.put("LilyPad/a", ByteArray(1)) }
        assertTrue(refused.message!!.startsWith("read-only"))
        assertThrows(SecurityException::class.java) { real.delete("Notes-test/a.md") }
        assertEquals(0, server.requestCount)
    }

    @Test fun readingWorksAndATooBigFileIsRefused() {
        server.enqueue(MockResponse().setBody("content"))
        assertEquals("content", String(cloud().get("Notes-test/a b.md")))
        assertEquals("GET /remote.php/dav/files/ann/Notes-test/a%20b.md HTTP/1.1", server.takeRequest().requestLine)
        server.enqueue(MockResponse().setBody("x".repeat(2000)))
        assertThrows(TooLarge::class.java) { cloud().get("Notes-test/a.md") }
        server.enqueue(MockResponse().setChunkedBody("x".repeat(2000), 100))
        assertThrows(TooLarge::class.java) { cloud().get("Notes-test/a.md") }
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
        AppLog.http("GET Notes-test/secret plan.md -> 404")
        AppLog.error("sync", SecurityException("refused: outside the app's folders (Notes-test/secret plan.md)"))
        AppLog.error("sync", IOException("list: HTTP 500"))
        val journal = AppLog.text()
        assertTrue(journal, "secret" !in journal)
        assertTrue(journal, "GET -> 404" in journal && "list: HTTP 500" in journal && "SecurityException" in journal)
    }
}
