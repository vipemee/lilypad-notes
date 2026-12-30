package io.github.vipemee.lilypad

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.CaptureActivity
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch

/** LilyPad Bridge on the phone: what is said of it, the scanner, the camera permission, the pairing. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class ComputersTest {
    private val pc = JSONObject(File("../core/src/test/resources/bridge/vectors.json").readText()).getJSONObject("computer")
    private val file = "ann:LilyPad/bridges/${pc.getString("id")}.json"

    private fun every(view: View): List<View> =
        listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { every(g.getChildAt(it)) } } ?: emptyList())
    private fun views(a: Activity) = every(a.window.decorView)
    private fun shown(a: Activity) = texts(a.window.decorView)
    private fun tap(a: Activity, text: String) {
        views(a).filterIsInstance<Button>().first { it.text.toString() == text }.performClick()
        idle()
    }
    private fun tapCard(a: Activity, text: String) {
        views(a).first { it is ViewGroup && it.hasOnClickListeners() && text in texts(it) }.performClick()
        idle()
    }
    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun message() = dialog().findViewById<TextView>(android.R.id.message)!!.text.toString()
    private fun yes() {
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
    }
    private fun computers() = Robolectric.buildActivity(ComputersActivity::class.java).setup().get()
    private fun hasCamera() = shadowOf(testApp.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    /** What was opened since last asked, the latest first. */
    private fun started(a: Activity) = generateSequence { shadowOf(a).nextStartedActivity }.toList()

    private fun asked(a: AppCompatActivity) = shadowOf(a).lastRequestedPermission?.requestedPermissions?.toList()
    private fun answer(a: AppCompatActivity, yes: Boolean) {
        if (yes) shadowOf(testApp).grantPermissions(Manifest.permission.CAMERA)
        a.onRequestPermissionsResult(
            shadowOf(a).lastRequestedPermission.requestCode, arrayOf(Manifest.permission.CAMERA),
            intArrayOf(if (yes) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED),
        )
        idle()
    }

    /** Scans [text] on [a], where the camera is already allowed; the pairing screen it opens. */
    private fun scan(a: ComputersActivity, text: String): PairActivity {
        started(a)
        tap(a, "Scan the QR code")
        val scanner = started(a).single()
        assertEquals(CaptureActivity::class.java.name, scanner.component!!.className)
        assertEquals("QR_CODE", scanner.getStringExtra(Intents.Scan.FORMATS))
        shadowOf(a).receiveResult(scanner, Activity.RESULT_OK, Intent().putExtra(Intents.Scan.RESULT, text))
        idle()
        val next = started(a).single()
        assertEquals(PairActivity::class.java.name, next.component!!.className)
        assertEquals("unchanged", text, next.dataString)
        return Robolectric.buildActivity(PairActivity::class.java, next).setup().get()
    }

    @Test fun theSettingsStartWithComputersWhichSaysWhatTheProgramIs() {
        signIn()
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val all = shown(settings)
        assertTrue(all.toString(), all.indexOf("Computers") in 0 until all.indexOf("Notes folder"))
        tapCard(settings, "Computers")
        assertEquals(ComputersActivity::class.java.name, started(settings).single().component!!.className)

        val screen = computers()
        val said = shown(screen).joinToString("\n")
        for (part in listOf("Windows and Linux", "Obsidian", "When you do not need it", "github.com/vipemee/lilypad-bridge/releases", "Scan the QR code")) {
            assertTrue(said, part in said)
        }
        assertFalse("none yet", "Paired computers" in said)

        tap(screen, "Copy the address")
        val copied = screen.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        assertEquals("https://github.com/vipemee/lilypad-bridge/releases", copied)
        tap(screen, "Send the address")
        @Suppress("DEPRECATION") val send = started(screen).single().getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertTrue(copied in send.getStringExtra(Intent.EXTRA_TEXT)!!)
        tap(screen, "Open the guide")
        assertEquals(Uri.parse("https://github.com/vipemee/lilypad-bridge#readme"), started(screen).single().data)
    }

    @Test fun theCameraIsAskedForOnlyWhenTheCodeIsScanned() {
        val out = computers()
        tap(out, "Scan the QR code")
        assertEquals("Sign in to your Murena account first.", ShadowToast.getTextOfLatestToast())
        assertNull(asked(out))

        signIn()
        val none = computers()
        tap(none, "Scan the QR code")
        assertEquals("This device has no camera.", ShadowToast.getTextOfLatestToast())
        assertNull(asked(none))

        hasCamera()
        val screen = computers()
        assertNull(asked(screen))
        tap(screen, "Scan the QR code")
        assertEquals(listOf(Manifest.permission.CAMERA), asked(screen))
        answer(screen, false)
        assertTrue(message(), "scan the code with the camera app" in message())
        started(screen)
        yes()
        val settings = started(screen).single()
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.action)
        assertEquals("package:${testApp.packageName}", settings.dataString)
        val again = computers()
        tap(again, "Scan the QR code")
        answer(again, true)
        assertEquals(CaptureActivity::class.java.name, started(again).first().component!!.className)
    }

    @Test fun aScannedComputerIsToldAtOnceWithoutAnyEncryptedFolder() {
        signInAndSync()
        hasCamera()
        shadowOf(testApp).grantPermissions(Manifest.permission.CAMERA)
        val screen = computers()
        assertTrue(shown(scan(screen, "https://example.org/menu")).any { "could not be read" in it })
        assertTrue(testApp.locks!!.computers.isEmpty())

        val pair = scan(screen, pc.getString("link"))
        assertTrue(shown(pair).toString(), pc.getString("code").chunked(3).joinToString(" ") in shown(pair))
        settle()
        assertNull("not before the codes were compared", testApp.server.files[file])
        // A sync that lasts does not hold it back.
        val hold = CountDownLatch(1)
        testApp.cloud.trouble = {
            if (it == "list Notes") hold.await()
            null
        }
        testApp.library.sync(full = true)
        try {
            tap(pair, "The code is the same")
            val until = System.currentTimeMillis() + 5000
            while (testApp.locks!!.untold && System.currentTimeMillis() < until) Thread.sleep(10)
            assertNotNull(testApp.server.files[file])
            assertTrue(testApp.library.syncing)
        } finally {
            hold.countDown()
        }
        testApp.cloud.trouble = null
        settle()
        assertEquals("Paired. The computer goes on by itself.", ShadowToast.getTextOfLatestToast())
        val first = testApp.server.text(file)!!

        // Its keys follow when a folder is encrypted.
        testApp.library.lock("Projects")
        sync()
        val withKeys = testApp.server.text(file)!!
        assertTrue("longer by a key", withKeys.length > first.length + 40)

        // Removed: it is told at once too.
        val again = computers()
        assertTrue("Office PC" in shown(again) && "Paired computers" in shown(again))
        tapCard(again, "Office PC")
        yes()
        settle()
        assertTrue(testApp.server.text(file)!!.length < withKeys.length)
        assertFalse("Office PC" in shown(again))
        assertFalse(testApp.locks!!.untold)
    }

    @Test fun pairedOfflineTheComputerIsToldByTheNextSync() {
        signInAndSync()
        val pair = Robolectric.buildActivity(PairActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.parse(pc.getString("link")))).setup().get()
        testApp.cloud.trouble = { IOException("cut") }
        tap(pair, "The code is the same")
        settle()
        assertEquals("Paired. The computer goes on once this phone reaches Murena.", ShadowToast.getTextOfLatestToast())
        settle()
        testApp.cloud.trouble = null
        assertNull(testApp.server.files[file])
        assertTrue(testApp.locks!!.untold)
        sync()
        assertNotNull(testApp.server.files[file])
        assertFalse(testApp.locks!!.untold)
    }

    /** Android refuses to open the camera app for an app that declares the camera and was not given it. */
    @Test fun takingAPhotoAsksForTheCameraFirst() {
        signInAndSync()
        fun editor() = Robolectric.buildActivity(EditActivity::class.java, EditActivity.intent(testApp, "Welcome.md")).setup().get()
        fun take(screen: EditActivity) {
            screen.chooseImage()
            idle()
            dialog().listView.let { it.performItemClick(it.getChildAt(1), 1, 1) }
            idle()
        }
        fun opened(screen: EditActivity) = started(screen).any { it.action == MediaStore.ACTION_IMAGE_CAPTURE }
        val screen = editor()
        take(screen)
        assertEquals(listOf(Manifest.permission.CAMERA), asked(screen))
        assertFalse(opened(screen))
        answer(screen, false)
        assertTrue(message(), "insert it from the gallery" in message())
        assertFalse(opened(screen))
        val again = editor()
        take(again)
        assertNull(ShadowToast.getTextOfLatestToast())
        answer(again, true)
        // FileProvider only knows "/" between folders, so it finds no file on Windows.
        if (File.separatorChar == '\\') assertEquals("No app can open this.", ShadowToast.getTextOfLatestToast()) else assertTrue(opened(again))
    }

    @Test fun theFirstEncryptedFolderAndTheTourMentionIt() {
        signInAndSync()
        testApp.library.lock("Projects")
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get().also { settle() }
        fun said() = every(dialog().window!!.decorView).filterIsInstance<TextView>().any { "LilyPad Bridge" in it.text }
        screen.showRecoveryKey()
        idle()
        assertTrue(said())
        yes()
        screen.showRecoveryKey()
        idle()
        assertFalse("later the key alone", said())

        val tour = Robolectric.buildActivity(TourActivity::class.java).setup().get()
        repeat(6) { tap(tour, "Next") }
        tap(tour, "More about LilyPad Bridge")
        assertEquals(ComputersActivity::class.java.name, started(tour).first().component!!.className)
    }

    @Test fun theLicencesOfTheScannerAreShown() {
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        screen.about()
        idle()
        dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        idle()
        val all = every(dialog().window!!.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
        assertTrue("ZXing Android Embedded" in all && "Apache License" in all && "Knut Sveidqvist" in all)
    }

    @Test @Config(qualifiers = "fr") fun inFrench() {
        assertTrue("Scanner le code QR" in shown(computers()))
    }
}
