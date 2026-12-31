package io.github.vipemee.lilypad

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.Filter
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import io.github.vipemee.lilypad.core.Ingredient
import io.github.vipemee.lilypad.core.Ingredients
import io.github.vipemee.lilypad.core.Known
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Templates
import io.github.vipemee.pond.ui.button
import io.github.vipemee.pond.ui.confirm
import io.github.vipemee.pond.ui.dp
import io.github.vipemee.pond.ui.label
import kotlin.concurrent.thread

/**
 * A new recipe: for how many people it is, its ingredients, each with its quantity apart, then the recipe itself. The ingredients of
 * the other recipes are proposed, then the quantities they give. The note is made at the end only.
 */
class RecipeActivity : AppCompatActivity() {
    private class Row(val view: View, val name: AutoCompleteTextView, val quantity: AutoCompleteTextView)

    private val rows = ArrayList<Row>()
    @Volatile private var known: List<Known> = emptyList()
    private lateinit var people: EditText
    private lateinit var list: LinearLayout
    private lateinit var first: ScrollView
    private lateinit var second: LinearLayout
    private lateinit var steps: EditText
    private lateinit var back: MaterialButton
    private lateinit var next: MaterialButton
    private var writing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        people = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(MAX_SERVINGS.toString().length))
            hint = getString(R.string.servings_number)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_NEXT
            setText(savedInstanceState?.getString(PEOPLE).orEmpty())
            setOnEditorActionListener { _, _, _ ->
                rows.first().name.requestFocus()
                true
            }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        first = ScrollView(this).apply {
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(16), dp(12), dp(16), dp(12))
                    addView(label(getString(R.string.recipe_ask_people)))
                    addView(label(getString(R.string.recipe_ask_people_how), muted = true, size = 13f))
                    addView(people, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
                    addView(label(getString(R.string.recipe_ask_ingredients)))
                    addView(label(getString(R.string.recipe_ask_ingredients_how), muted = true, size = 13f))
                    addView(list)
                    addView(button(getString(R.string.recipe_add), outlined = true) { row().name.requestFocus() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                },
            )
        }
        steps = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            hint = getString(R.string.recipe_steps_hint)
            setText(savedInstanceState?.getString(STEPS).orEmpty())
        }
        second = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(label(getString(R.string.recipe_ask_steps)))
            addView(steps, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        back = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply { setText(R.string.tour_back) }
        next = MaterialButton(this)
        val bar = LinearLayout(this).apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
            addView(back, LinearLayout.LayoutParams(0, dp(52), 1f))
            addView(next, LinearLayout.LayoutParams(0, dp(52), 1f))
        }
        frame(
            intent.getStringExtra(TITLE).orEmpty(), true,
            first to LinearLayout.LayoutParams(-1, 0, 1f),
            second to LinearLayout.LayoutParams(-1, 0, 1f),
            bar to LinearLayout.LayoutParams(-1, -2),
        ).setNavigationOnClickListener { leave() }
        onBackPressedDispatcher.addCallback(this) { goBack() }
        back.setOnClickListener { goBack() }
        next.setOnClickListener { if (writing) save() else if (peopleGiven()) show(true) }

        val names = savedInstanceState?.getStringArrayList(NAMES).orEmpty()
        val quantities = savedInstanceState?.getStringArrayList(QUANTITIES).orEmpty()
        names.zip(quantities).forEach { (name, quantity) -> row(name, quantity) }
        if (rows.isEmpty()) row()
        if (savedInstanceState == null) people.requestFocus()
        show(savedInstanceState?.getBoolean(WRITING) ?: false)

        val library = library
        thread {
            val found = Ingredients.known(library.files().asSequence().filter { Paths.isNote(it) }.mapNotNull { library.text(it) })
            known = found
        }.also { reading = it }
    }

    /** For tests: the reading of the other recipes. */
    internal var reading: Thread? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PEOPLE, people.text.toString())
        outState.putStringArrayList(NAMES, ArrayList(rows.map { it.name.text.toString() }))
        outState.putStringArrayList(QUANTITIES, ArrayList(rows.map { it.quantity.text.toString() }))
        outState.putString(STEPS, steps.text.toString())
        outState.putBoolean(WRITING, writing)
    }

    private fun show(recipe: Boolean) {
        writing = recipe
        first.visibility = if (recipe) View.GONE else View.VISIBLE
        second.visibility = if (recipe) View.VISIBLE else View.GONE
        next.setText(if (recipe) R.string.recipe_save else R.string.tour_next)
        if (recipe) steps.requestFocus()
    }

    private fun goBack() = if (writing) show(false) else leave()

    private fun ingredients() = rows.map { Ingredient(it.name.text.toString().trim(), it.quantity.text.toString().trim()) }

    /** A number of people, or nothing: a recipe may not say it. */
    private fun peopleGiven(): Boolean {
        val said = people.text.toString()
        if (said.isEmpty() || said.toIntOrNull() in 1..MAX_SERVINGS) return true
        people.requestFocus()
        say(R.string.recipe_people_invalid)
        return false
    }

    /** "For 4 people", as the note says it. */
    private fun peopleLine() = when (val n = people.text.toString().toIntOrNull()) {
        null -> ""
        1 -> getString(R.string.recipe_for_one)
        else -> getString(R.string.recipe_for, n)
    }

    private fun leave() {
        if (people.text.isEmpty() && steps.text.isBlank() && ingredients().all { it.name.isEmpty() && it.quantity.isEmpty() }) return finish()
        confirm(getString(R.string.recipe_leave), getString(R.string.recipe_leave_yes)) { finish() }
    }

    private fun save() {
        if (!mayWrite()) return
        val items = ingredients()
        if (items.any { it.name.isEmpty() && it.quantity.isNotEmpty() }) {
            show(false)
            rows[items.indexOfFirst { it.name.isEmpty() && it.quantity.isNotEmpty() }].name.requestFocus()
            return say(R.string.recipe_no_name)
        }
        val title = intent.getStringExtra(TITLE).orEmpty()
        val text = Templates.recipe(title, getString(R.string.recipe_ingredients), getString(R.string.recipe_steps), items, steps.text.toString(), peopleLine())
        val path = library.create(intent.getStringExtra(FOLDER).orEmpty(), title, text) ?: return say(R.string.name_invalid)
        send()
        startActivity(ReadActivity.intent(this, path))
        finish()
    }

    /** A line to fill in, after the others. */
    private fun row(name: String = "", quantity: String = ""): Row {
        val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fun field(hint: Int, text: String, flags: Int) = AutoCompleteTextView(this).apply {
            this.hint = getString(hint)
            inputType = InputType.TYPE_CLASS_TEXT or flags
            setSingleLine()
            setText(text)
            threshold = 1
            imeOptions = EditorInfo.IME_ACTION_NEXT
        }
        val what = field(R.string.recipe_ingredient, name, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        val much = field(R.string.recipe_quantity, quantity, 0)
        val row = Row(line, what, much)
        what.setAdapter(Proposals { typed -> Ingredients.propose(known, typed).map { it.name } })
        much.setAdapter(Proposals { typed -> Ingredients.quantities(known, what.text.toString()).filter { it.startsWith(typed, ignoreCase = true) } })
        // Its quantity is asked next, with those of the other recipes in sight.
        what.setOnItemClickListener { _, _, _, _ -> much.requestFocus() }
        much.setOnFocusChangeListener { _, on -> if (on && much.text.isEmpty()) much.post { offer(much, what) } }
        much.setOnClickListener { offer(much, what) }
        much.setOnEditorActionListener { _, _, _ ->
            val at = rows.indexOf(row)
            (rows.getOrNull(at + 1) ?: row()).name.requestFocus()
            true
        }
        line.addView(what, LinearLayout.LayoutParams(0, -2, 3f))
        line.addView(much, LinearLayout.LayoutParams(0, -2, 2f).apply { marginStart = dp(8) })
        line.addView(
            button("\u2715", outlined = true) {
                rows.remove(row)
                list.removeView(line)
                if (rows.isEmpty()) row()
            }.apply {
                contentDescription = getString(R.string.recipe_remove)
                minWidth = 0
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
            },
            LinearLayout.LayoutParams(dp(48), -2).apply { marginStart = dp(8) },
        )
        rows.add(row)
        list.addView(line, LinearLayout.LayoutParams(-1, -2))
        return row
    }

    /** Every quantity known for this ingredient, before anything is typed. */
    private fun offer(field: AutoCompleteTextView, name: AutoCompleteTextView) {
        if (isFinishing || !field.isAttachedToWindow || !field.hasFocus()) return
        val all = Ingredients.quantities(known, name.text.toString())
        if (all.isEmpty() || field.text.isNotEmpty()) return
        (field.adapter as Proposals).set(all)
        field.showDropDown()
    }

    /** What [find] gives for the text typed; the keyboard's own spelling (accents, case) does not matter to it. */
    private inner class Proposals(private val find: (String) -> List<String>) : ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line) {
        fun set(all: List<String>) {
            setNotifyOnChange(false)
            clear()
            addAll(all)
            notifyDataSetChanged()
        }

        private val filter = object : Filter() {
            override fun performFiltering(typed: CharSequence?) = FilterResults().apply {
                val found = find(typed?.toString().orEmpty()).take(MOST)
                values = found
                count = found.size
            }

            override fun publishResults(typed: CharSequence?, results: FilterResults) {
                @Suppress("UNCHECKED_CAST")
                set(results.values as? List<String> ?: emptyList())
            }
        }

        override fun getFilter() = filter
    }

    companion object {
        private const val FOLDER = "folder"
        private const val TITLE = "title"
        private const val PEOPLE = "people"
        private const val NAMES = "names"
        private const val QUANTITIES = "quantities"
        private const val STEPS = "steps"
        private const val WRITING = "writing"
        private const val MOST = 30

        fun intent(context: Context, folder: String, title: String): Intent =
            Intent(context, RecipeActivity::class.java).putExtra(FOLDER, folder).putExtra(TITLE, title)
    }
}
