package io.github.vipemee.lilypad

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.vipemee.lilypad.core.Computer
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.LoginActivity
import io.github.vipemee.pond.ui.Page
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.card
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.R as PondR

/**
 * The camera, asked for only when [go] needs it. Android also refuses to open the camera app for an app that
 * declares this permission and was not given it: taking a photo goes through here too. [refused] says what is
 * not possible without it, and what is.
 */
class CameraAccess(private val activity: AppCompatActivity, private val refused: Int, private val go: () -> Unit) {
    private val ask = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go() else explain() }

    fun use() {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) go()
        else ask.launch(Manifest.permission.CAMERA)
    }

    /** Android may no longer ask by itself: the way to its settings is given. */
    private fun explain() {
        MaterialAlertDialogBuilder(activity).setTitle(R.string.camera_refused).setMessage(refused)
            .setPositiveButton(R.string.camera_settings) { _, _ ->
                activity.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
            }
            .setNegativeButton(PondR.string.pond_cancel, null).show()
    }
}

private fun AppCompatActivity.launch(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { say(R.string.no_app) }
}

/**
 * "Associated device", as in HopMap: LilyPad Notes Desktop, where to get it, and the computers paired with this phone.
 * Also opened by the link in the QR code, read by a camera app. Any web page or app can open such a link: nothing
 * is given before the user has compared the code with the one on the computer.
 */
class AssociatedDeviceActivity : AppCompatActivity() {
    private lateinit var page: Page
    private var check: AlertDialog? = null

    /** Never written in the journal: the code holds a secret. */
    private val scanner = registerForActivityResult(ScanContract()) { result -> result.contents?.let { pair(it) } }
    private val camera = CameraAccess(this, R.string.camera_refused_scan) {
        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(getString(R.string.pair_scan_prompt)).setBeepEnabled(false))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = Page(this, getString(R.string.device_title), back = true)
        page.onPull = { done -> library.sync { done() } }
        // Not again when Android brings the screen back.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) intent.dataString?.let { pair(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let { pair(it) }
    }

    /** Also back from the sign-in. */
    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        check?.dismiss()
        super.onDestroy()
    }

    private fun render() {
        page.clear()
        val computers = runCatching { app.locks }.getOrNull()?.computers.orEmpty()
        val state = when (computers.size) {
            0 -> getString(R.string.device_state_none)
            1 -> getString(R.string.device_state_paired)
            else -> getString(R.string.device_state_several, computers.size)
        }
        page.add(label(state, size = 18f).apply { setTypeface(typeface, Typeface.BOLD) })
        for (computer in computers) {
            val unpair = button(getString(R.string.unpair), outlined = true) { unpair(computer) }
            unpair.contentDescription = getString(R.string.unpair_title, computer.name)
            page.add(card(computer.name, end = unpair))
        }
        page.add(label(getString(R.string.device_help), size = 14f))
        page.button(getString(R.string.pair_bridge)) { scan() }

        page.add(label(getString(R.string.bridge_get_title), size = 18f).apply { setTypeface(typeface, Typeface.BOLD) }, top = 16)
        page.add(label(getString(R.string.bridge_get_text), size = 14f))
        address(R.string.bridge_releases_label, RELEASES)
        address(R.string.bridge_project_label, PROJECT)
        page.button(getString(R.string.bridge_send), outlined = true) { sendAddresses() }
    }

    /** Read on a phone, to be opened on a computer: it can be typed, copied or sent. */
    private fun address(title: Int, url: String) {
        val name = getString(title)
        page.add(label(name).apply { setTypeface(typeface, Typeface.BOLD) }, top = 8)
        page.add(
            label(url.removePrefix("https://")).apply {
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
            },
        )
        fun choice(text: Int, act: () -> Unit) =
            page.add(button(getString(text), outlined = true, onClick = act).apply { contentDescription = getString(text) + ": " + name })
        choice(R.string.bridge_open) { launch(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        choice(R.string.bridge_copy) { copy(name, url) }
    }

    private fun copy(name: String, url: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(name, url))
        // From Android 13 on, the system says it itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) say(R.string.bridge_copied)
    }

    private fun sendAddresses() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, getString(R.string.bridge_send_text, RELEASES, PROJECT))
        launch(Intent.createChooser(send, getString(R.string.bridge_send)))
    }

    private fun needsAccount() {
        MaterialAlertDialogBuilder(this).setTitle(R.string.pair_title).setMessage(R.string.device_needs_account)
            .setPositiveButton(PondR.string.pond_sign_in) { _, _ -> LoginActivity.ask(this) }
            .setNegativeButton(PondR.string.pond_cancel, null).show()
    }

    private fun scan() = when {
        pond.account == null -> needsAccount()
        !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) -> say(R.string.scan_no_camera)
        else -> camera.use()
    }

    /** [link] was scanned here or opened by a camera app: the user compares the code, then the computer is told. */
    private fun pair(link: String) {
        check?.dismiss()
        val computer = Computer.parse(link, System.currentTimeMillis()) ?: return say(R.string.pair_not_code)
        if (pond.account == null) return needsAccount()
        val locks = runCatching { app.locks }.getOrNull() ?: return say(R.string.locks_unreadable)
        check = MaterialAlertDialogBuilder(this).setTitle(R.string.pair_check_title)
            .setMessage(getString(R.string.pair_check_text, computer.name, computer.code.chunked(3).joinToString(" ")))
            .setCancelable(false)
            .setPositiveButton(R.string.pair_match) { _, _ ->
                locks.pair(computer)
                tell(R.string.pair_done, R.string.pair_later)
            }
            .setNegativeButton(R.string.pair_mismatch) { _, _ -> say(R.string.pair_aborted) }.show()
    }

    private fun unpair(computer: Computer) {
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.unpair_title, computer.name)).setMessage(R.string.unpair_text)
            .setPositiveButton(R.string.unpair_ok) { _, _ ->
                app.locks?.unpair(computer.id)
                tell(R.string.unpair_done, R.string.unpair_later)
            }
            .setNegativeButton(PondR.string.pond_cancel, null).show()
    }

    private fun tell(done: Int, later: Int) {
        render()
        val app = app // this screen may be gone when the answer comes
        library.tellComputers { told ->
            Toast.makeText(app, if (told) done else later, Toast.LENGTH_LONG).show()
            if (!told) app.syncAll()
        }
    }

    companion object {
        const val PROJECT = "https://github.com/vipemee/lilypad-notes-desktop"
        const val RELEASES = "$PROJECT/releases"
    }
}
