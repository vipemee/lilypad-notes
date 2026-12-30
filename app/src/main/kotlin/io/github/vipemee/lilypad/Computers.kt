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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.vipemee.lilypad.core.Computer
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.Page
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.card
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.ui.padded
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

/** LilyPad Bridge: what it is, where to get it, and the computers paired with this phone. */
class ComputersActivity : AppCompatActivity() {
    private lateinit var page: Page

    /** What is read goes the way of a link opened by a camera app. Never written in the journal: it holds a secret. */
    private val scanner = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { startActivity(Intent(this, PairActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(it))) }
    }
    private val camera = CameraAccess(this, R.string.camera_refused_scan) {
        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(getString(R.string.scan_prompt)).setBeepEnabled(false))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Below the text, always in sight: it is what the computer asks for.
        val bottom = padded(button(getString(R.string.scan_qr)) { scan() }).apply { setPadding(dp(12), dp(4), dp(12), dp(4)) }
        page = Page(this, getString(R.string.computers), back = true, bottom = bottom)
        page.onPull = { done -> library.sync { done() } }
    }

    /** Also back from the pairing. */
    override fun onResume() {
        super.onResume()
        render()
    }

    private fun scan() = when {
        pond.account == null -> say(R.string.scan_signed_out)
        !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) -> say(R.string.scan_no_camera)
        else -> camera.use()
    }

    private fun render() {
        page.clear()
        page.add(label(getString(R.string.computers_explain)))
        paired()
        page.heading(getString(R.string.bridge_why))
        page.add(label(getString(R.string.bridge_why_text)))
        page.heading(getString(R.string.bridge_not_needed))
        page.add(label(getString(R.string.bridge_not_needed_text)))
        page.heading(getString(R.string.bridge_steps))
        page.add(label(getString(R.string.bridge_step_get)))
        page.add(
            label(RELEASES.removePrefix("https://")).apply {
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
            },
        )
        page.button(getString(R.string.bridge_share), outlined = true) { share() }
        page.button(getString(R.string.bridge_copy), outlined = true) { copy() }
        page.add(label(getString(R.string.bridge_step_open)))
        page.add(label(getString(R.string.bridge_step_pair)))
        page.add(label(getString(R.string.bridge_step_edit)))
        page.button(getString(R.string.bridge_guide), outlined = true) { launch(Intent(Intent.ACTION_VIEW, Uri.parse(GUIDE))) }
    }

    private fun paired() {
        val locks = runCatching { app.locks }.getOrNull() ?: return
        if (locks.computers.isEmpty()) return
        page.heading(getString(R.string.computers_paired))
        for (computer in locks.computers) {
            page.add(
                card(computer.name, getString(R.string.computer_unpair), onClick = {
                    confirm(getString(R.string.computer_unpair_text, computer.name), getString(R.string.computer_unpair)) {
                        locks.unpair(computer.id)
                        val app = app
                        library.tellComputers { told -> if (!told) app.syncAll() }
                        render()
                    }
                }),
            )
        }
    }

    /** To the computer, by the app the user picks. */
    private fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, getString(R.string.bridge_share_text, RELEASES))
        launch(Intent.createChooser(send, getString(R.string.bridge_share)))
    }

    private fun copy() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("LilyPad Bridge", RELEASES))
        // From Android 13 on, the system says it itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) say(R.string.bridge_copied)
    }

    companion object {
        const val RELEASES = "https://github.com/vipemee/lilypad-bridge/releases"
        const val GUIDE = "https://github.com/vipemee/lilypad-bridge#readme"
    }
}

/**
 * Opened by the QR code LilyPad Bridge shows, read here or by a camera app. Any web page or app can open such a
 * link: nothing is given before the user has compared the code with the one on the computer.
 */
class PairActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = Page(this, getString(R.string.computers), back = true)
        page.onPull = { it() }
        val computer = intent.dataString?.let { Computer.parse(it, System.currentTimeMillis()) }
        val locks = runCatching { app.locks }.getOrNull()
        when {
            computer == null -> page.note(getString(R.string.pair_not_read))
            locks == null -> page.note(getString(R.string.signed_out_text))
            else -> {
                page.add(label(getString(R.string.pair_text, computer.name)))
                page.add(label(computer.code.chunked(3).joinToString(" "), size = 32f))
                page.add(label(getString(R.string.pair_warning), muted = true, size = 14f))
                page.button(getString(R.string.pair_yes)) {
                    locks.pair(computer)
                    val app = app // this screen is gone when the answer comes
                    library.tellComputers { told ->
                        Toast.makeText(app, if (told) R.string.pair_done else R.string.pair_later, Toast.LENGTH_LONG).show()
                        if (!told) app.syncAll()
                    }
                    finish()
                }
                page.button(getString(PondR.string.pond_cancel), outlined = true) { finish() }
            }
        }
    }
}
