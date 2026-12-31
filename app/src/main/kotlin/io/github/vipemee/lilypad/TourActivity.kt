package io.github.vipemee.lilypad

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import io.github.vipemee.pond.pond
import io.github.vipemee.pond.ui.LoginActivity
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.color
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.label
import io.github.vipemee.pond.R as PondR

/** The guided tour, at the first start and from Settings, as in the sibling apps: one subject a page. */
class TourActivity : AppCompatActivity() {
    private val pages = listOf(::welcome, ::account, ::folder, ::notes, ::recipes, ::share, ::locked, ::privacy, ::permissions, ::ready)
    private var page = 0

    private lateinit var progress: ProgressBar
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var back: MaterialButton
    private lateinit var next: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.tour_name)
        page = (savedInstanceState?.getInt("page") ?: 0).coerceIn(pages.indices)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = pages.size }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(20))
        }
        scroll = ScrollView(this).apply { addView(body) }
        back = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle)
        next = MaterialButton(this)
        val bar = LinearLayout(this).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        bar.addView(back, LinearLayout.LayoutParams(0, dp(52), 1f))
        bar.addView(next, LinearLayout.LayoutParams(0, dp(52), 1f))
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(progress, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(20), dp(12), dp(20), 0) })
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(bar)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this) { goBack() }
        back.setOnClickListener { goBack() }
        next.setOnClickListener { if (page == pages.lastIndex) end() else show(page + 1) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", page)
        super.onSaveInstanceState(outState)
    }

    /** Back from the sign-in: the account page may have changed. */
    override fun onResume() {
        super.onResume()
        render()
    }

    private fun goBack() = if (page == 0) end() else show(page - 1)

    private fun end() {
        prefs(this).edit().putBoolean(SHOWN, true).apply()
        finish()
    }

    private fun show(index: Int) {
        page = index
        render()
        scroll.scrollTo(0, 0)
    }

    private fun render() {
        body.removeAllViews()
        progress.progress = page + 1
        progress.contentDescription = getString(R.string.tour_progress, page + 1, pages.size)
        back.setText(if (page == 0) R.string.tour_skip else R.string.tour_back)
        next.setText(if (page == pages.lastIndex) R.string.tour_start else R.string.tour_next)
        pages[page]()
    }

    // ── pages ──────────────────────────────────────────────────────────────

    private fun welcome() {
        heading(R.string.tour_welcome_title)
        text(R.string.tour_welcome_text)
        info(R.string.tour_read, R.string.tour_read_text)
        info(R.string.tour_beta, R.string.tour_beta_text)
    }

    private fun account() {
        heading(R.string.tour_account_title)
        text(R.string.tour_account_text)
        val account = pond.account
        if (account != null) {
            add(label("\u2713  " + getString(PondR.string.pond_signed_in_as, account.login)).apply { setTypeface(typeface, Typeface.BOLD) })
        } else {
            add(button(getString(PondR.string.pond_sign_in)) { LoginActivity.ask(this) })
        }
    }

    private fun folder() {
        heading(R.string.tour_folder_title)
        add(label(getString(R.string.tour_folder_text, Prefs.folder(this))))
        info(R.string.tour_folder_copy, R.string.tour_folder_copy_text)
    }

    private fun notes() {
        heading(R.string.tour_notes_title)
        info(R.string.tour_notes_add, R.string.tour_notes_add_text)
        info(R.string.tour_notes_press, R.string.tour_notes_press_text)
        info(R.string.tour_notes_sync, R.string.tour_notes_sync_text)
        info(R.string.tour_notes_lost, R.string.tour_notes_lost_text)
    }

    private fun recipes() {
        heading(R.string.tour_recipes_title)
        info(R.string.tour_recipes_ask, R.string.tour_recipes_ask_text)
        info(R.string.tour_recipes_servings, R.string.tour_recipes_servings_text)
        info(R.string.tour_recipes_send, R.string.tour_recipes_send_text)
    }

    private fun share() {
        heading(R.string.tour_share_title)
        text(R.string.tour_share_text)
        info(R.string.tour_who_group, R.string.tour_who_group_text)
    }

    private fun locked() {
        heading(R.string.tour_locked_title)
        text(R.string.tour_locked_text)
        info(R.string.recovery_key, R.string.tour_locked_key)
        info(R.string.device_title, R.string.tour_locked_computer)
        add(button(getString(R.string.device_title), outlined = true) { startActivity(Intent(this, AssociatedDeviceActivity::class.java)) })
    }

    private fun privacy() {
        heading(R.string.tour_privacy_title)
        reveal(R.string.tour_who_murena, R.string.tour_who_murena_text)
        reveal(R.string.tour_who_group, R.string.tour_who_group_text)
        reveal(R.string.tour_who_account, R.string.tour_who_account_text)
        reveal(R.string.tour_who_phone, R.string.tour_who_phone_text)
        reveal(R.string.tour_who_web, R.string.tour_who_web_text)
    }

    private fun permissions() {
        heading(R.string.tour_perm_title)
        text(R.string.tour_perm_intro)
        info(R.string.tour_perm_network, R.string.tour_perm_network_why)
        info(R.string.tour_perm_state, R.string.tour_perm_state_why)
        info(R.string.tour_perm_camera, R.string.tour_perm_camera_why)
        text(R.string.tour_perm_never)
    }

    private fun ready() {
        heading(R.string.tour_ready_title)
        text(R.string.tour_ready_text)
    }

    // ── building blocks ────────────────────────────────────────────────────

    private fun add(view: View) = body.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

    private fun heading(res: Int) = add(
        label(getString(res), size = 24f).apply {
            setTypeface(typeface, Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        },
    )

    private fun text(res: Int) = add(label(getString(res)))

    private fun card(): LinearLayout {
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        add(
            MaterialCardView(this).apply {
                radius = dp(12).toFloat()
                strokeWidth = dp(1)
                strokeColor = color(PondR.color.hm_outline)
                addView(inner)
            },
        )
        return inner
    }

    private fun bold(text: String) = label(text).apply { setTypeface(typeface, Typeface.BOLD) }

    private fun info(title: Int, text: Int) {
        val card = card()
        card.addView(bold(getString(title)))
        card.addView(label(getString(text), size = 14f).apply { setPadding(0, dp(4), 0, 0) })
    }

    /** A question that opens on its answer. */
    private fun reveal(question: Int, answer: Int) {
        val inner = card()
        val shown: TextView = label(getString(answer), size = 14f).apply {
            setPadding(0, dp(6), 0, 0)
            visibility = View.GONE
        }
        val asked = bold("+  " + getString(question))
        inner.addView(asked)
        inner.addView(shown)
        val card = inner.parent as MaterialCardView
        card.isClickable = true
        card.isFocusable = true
        card.setOnClickListener {
            val open = shown.visibility != View.VISIBLE
            shown.visibility = if (open) View.VISIBLE else View.GONE
            asked.text = (if (open) "\u2013  " else "+  ") + getString(question)
        }
    }

    companion object {
        private const val SHOWN = "tourShown"

        fun shown(context: Context) = prefs(context).getBoolean(SHOWN, false)
    }
}
