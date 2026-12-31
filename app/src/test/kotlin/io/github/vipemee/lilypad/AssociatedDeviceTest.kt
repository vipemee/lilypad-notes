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
import android.widget.PopupMenu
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

/** LilyPad Notes Desktop on the phone: what is said of it, the scanner, the camera permission, the pairing. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class AssociatedDeviceTest {
    private val pc = JSONObject(File("../core/src/test/resources/bridge/vectors.json").readText()).getJSONObject("computer")
    private val PAIR = "Pair LilyPad Notes Desktop…"
    private val file = "ann:LilyPad/bridges/${pc.getString("id")}.json"

    private fun every(view: View): List<View> =
        listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { every(g.getChildAt(it)) } } ?: emptyList())
    private fun views(a: Activity) = every(a.window.decorView)
    private fun shown(a: Activity) = texts(a.window.decorView)
    private fun tap(a: Activity, text: String) {
        views(a).filterIsInstance<Button>().first { text in listOf(it.text.toString(), it.contentDescription?.toString()) }.performClick()
        idle()
    }
    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun message() = dialog().findViewById<TextView>(android.R.id.message)!!.text.toString()
    private fun yes() {
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
    }
    private fun device() = Robolectric.buildActivity(AssociatedDeviceActivity::class.java).setup().get()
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

    /** Scans [text] on [a], where the camera is already allowed. */
    private fun scan(a: AssociatedDeviceActivity, text: String) {
        started(a)
        tap(a, PAIR)
        val scanner = started(a).single()
        assertEquals(CaptureActivity::class.java.name, scanner.component!!.className)
        assertEquals("QR_CODE", scanner.getStringExtra(Intents.Scan.FORMATS))
        assertEquals("Scan the QR code shown by LilyPad Notes Desktop", scanner.getStringExtra(Intents.Scan.PROMPT_MESSAGE))
        shadowOf(a).receiveResult(scanner, Activity.RESULT_OK, Intent().putExtra(Intents.Scan.RESULT, text))
        idle()
    }

    @Test fun itIsInTheMenuAndNotInTheSettings() {
        signInAndSync()
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get().also { settle() }
        val menu = PopupMenu(main, View(main)).menu
        main.onCreateOptionsMenu(menu)
        val titles = (0 until menu.size()).map { menu.getItem(it).title.toString() }
        assertEquals(titles.toString(), titles.indexOf("Settings") - 1, titles.indexOf("Associated device"))
        main.onOptionsItemSelected(menu.getItem(titles.indexOf("Associated device")))
        assertEquals(AssociatedDeviceActivity::class.java.name, started(main).first().component!!.className)
        val settings = shown(Robolectric.buildActivity(SettingsActivity::class.java).setup().get())
        assertTrue(settings.toString(), settings.none { "Bridge" in it || "omputer" in it })
    }

    @Test fun itSaysWhatTheProgramIsAndWhereToGetIt() {
        signIn()
        val screen = device()
        val all = shown(screen)
        val order = listOf("No computer is associated", PAIR, "Get LilyPad Notes Desktop", "Download the program", "Project on GitHub", "Send both addresses").map { all.indexOf(it) }
        assertTrue(all.toString(), order.none { it < 0 } && order == order.sorted())
        assertTrue(all.any { "Obsidian" in it && "encrypted folders" in it && "do not need" in it })

        val releases = "https://github.com/vipemee/lilypad-notes-desktop/releases"
        val project = "https://github.com/vipemee/lilypad-notes-desktop"
        tap(screen, "Copy address: Download the program")
        assertEquals(releases, screen.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
        tap(screen, "Open in browser: Project on GitHub")
        assertEquals(Uri.parse(project), started(screen).first().data)
        tap(screen, "Send both addresses")
        @Suppress("DEPRECATION") val send = started(screen).single().getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertTrue(send.getStringExtra(Intent.EXTRA_TEXT)!!.let { ": $releases\n" in it && it.endsWith(": $project") })
    }

    @Test fun theCameraIsAskedForOnlyWhenTheCodeIsScanned() {
        val out = device()
        tap(out, PAIR)
        assertTrue(message(), "Sign in to your Murena account first" in message())
        assertNull(asked(out))

        signIn()
        val none = device()
        tap(none, PAIR)
        assertEquals("This device has no camera.", ShadowToast.getTextOfLatestToast())
        assertNull(asked(none))

        hasCamera()
        val screen = device()
        assertNull(asked(screen))
        tap(screen, PAIR)
        assertEquals(listOf(Manifest.permission.CAMERA), asked(screen))
        answer(screen, false)
        assertTrue(message(), "scan the code with the camera app" in message())
        started(screen)
        yes()
        val settings = started(screen).single()
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.action)
        assertEquals("package:${testApp.packageName}", settings.dataString)
        val again = device()
        tap(again, PAIR)
        answer(again, true)
        assertEquals(CaptureActivity::class.java.name, started(again).first().component!!.className)
    }

    @Test fun aScannedComputerIsToldAtOnceWithoutAnyEncryptedFolder() {
        signInAndSync()
        hasCamera()
        shadowOf(testApp).grantPermissions(Manifest.permission.CAMERA)
        val screen = device()
        scan(screen, "https://example.org/menu")
        assertTrue("Not a LilyPad Notes Desktop pairing code" in ShadowToast.getTextOfLatestToast())
        assertTrue(testApp.locks!!.computers.isEmpty())

        val code = pc.getString("code").chunked(3).joinToString(" ")
        scan(screen, pc.getString("link"))
        assertTrue(message(), code in message() && "Office PC" in message())
        dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals("Pairing cancelled: nothing was shared.", ShadowToast.getTextOfLatestToast())
        assertTrue(testApp.locks!!.computers.isEmpty())
        scan(screen, pc.getString("link"))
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
            yes()
            val until = System.currentTimeMillis() + 5000
            while (testApp.locks!!.untold && System.currentTimeMillis() < until) Thread.sleep(10)
            assertNotNull(testApp.server.files[file])
            assertTrue(testApp.library.syncing)
        } finally {
            hold.countDown()
        }
        testApp.cloud.trouble = null
        settle()
        assertEquals("LilyPad Notes Desktop paired. It now reads your encrypted folders.", ShadowToast.getTextOfLatestToast())
        val first = testApp.server.text(file)!!

        // Its keys follow when a folder is encrypted.
        testApp.library.lock("Projects")
        sync()
        val withKeys = testApp.server.text(file)!!
        assertTrue("longer by a key", withKeys.length > first.length + 40)

        // Removed: it is told at once too.
        val again = device()
        assertTrue(shown(again).toString(), shown(again).containsAll(listOf("Office PC", "A computer is associated", "Unpair…", PAIR)))
        tap(again, "Unpair “Office PC”")
        assertTrue(message(), "stolen" in message())
        yes()
        settle()
        assertTrue(testApp.server.text(file)!!.length < withKeys.length)
        assertTrue("No computer is associated" in shown(again) && "Office PC" !in shown(again))
        assertFalse(testApp.locks!!.untold)
    }

    @Test fun pairedOfflineTheComputerIsToldByTheNextSync() {
        signInAndSync()
        Robolectric.buildActivity(AssociatedDeviceActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.parse(pc.getString("link")))).setup().get()
        testApp.cloud.trouble = { IOException("cut") }
        yes()
        settle()
        assertEquals("LilyPad Notes Desktop paired. It goes on once this phone reaches Murena.", ShadowToast.getTextOfLatestToast())
        settle()
        testApp.cloud.trouble = null
        assertNull(testApp.server.files[file])
        assertTrue(testApp.locks!!.untold)
        sync()
        assertNotNull(testApp.server.files[file])
        assertFalse(testApp.locks!!.untold)
    }

    /** The link of a camera app comes while the screen is open; two computers may be paired. */
    @Test fun aSecondComputerIsPairedByALink() {
        signInAndSync()
        val link = pc.getString("link")
        val control = Robolectric.buildActivity(AssociatedDeviceActivity::class.java).setup()
        control.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        yes()
        control.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link.replace(pc.getString("id"), "0".repeat(32)))))
        assertEquals("still asked", 1, testApp.locks!!.computers.size)
        yes()
        settle()
        val all = shown(control.get())
        assertTrue(all.toString(), "2 computers are associated" in all && all.count { it == "Unpair…" } == 2)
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
        fun said() = every(dialog().window!!.decorView).filterIsInstance<TextView>().any { "LilyPad Notes Desktop" in it.text }
        screen.showRecoveryKey()
        idle()
        assertTrue(said())
        yes()
        screen.showRecoveryKey()
        idle()
        assertFalse("later the key alone", said())

        val tour = Robolectric.buildActivity(TourActivity::class.java).setup().get()
        repeat(6) { tap(tour, "Next") }
        tap(tour, "Associated device")
        assertEquals(AssociatedDeviceActivity::class.java.name, started(tour).first().component!!.className)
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
        assertTrue(shown(device()).containsAll(listOf("Appareil associé", "Aucun ordinateur n’est associé", "Associer LilyPad Notes Desktop…", "Obtenir LilyPad Notes Desktop")))
    }
}
