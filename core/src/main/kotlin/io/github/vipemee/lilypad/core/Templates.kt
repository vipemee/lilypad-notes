package io.github.vipemee.lilypad.core

/** The built-in notes to fill in. */
object Templates {
    /** What a text with Markdown of its own has somewhere: a list, a heading, a quote, a table, a picture, a fence, a rule. */
    private val MARKED = Regex("^\\s*(?:[-*+•]\\s|\\d+[.)]\\s|#{1,6}\\s|[>|☐☑☒]|!\\[|```|~~~|-{3,}\\s*$).*")

    /**
     * A title, the ingredients as a list, then the recipe itself. [ingredients] and [steps] are the headings. [people]:
     * "For 4 people", as [Servings.of] reads it; [Ingredients] never takes it for an ingredient. The signs are only in
     * the headings and that line: one in an ingredient would go to the list app.
     */
    fun recipe(title: String, ingredients: String, steps: String, items: List<Ingredient>, text: String, people: String = ""): String {
        val list = items.map { Ingredients.line(it) }.filter { it.isNotEmpty() }.joinToString("") { "- $it\n" }
        return "# 🍽️ $title\n\n## 🛒 $ingredients\n\n" + (if (people.isEmpty()) "" else "👥 **$people**\n\n") + "$list\n## 🍳 $steps\n\n" + numbered(text)
    }

    /** One step a line, numbered; a single one, or a text that has its own Markdown, stays as it was typed. */
    private fun numbered(text: String): String {
        val rows = text.trim().lines()
        val steps = rows.map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            steps.isEmpty() -> ""
            steps.size == 1 || rows.any { MARKED.matches(it) } -> text.trim() + "\n"
            else -> steps.withIndex().joinToString("") { (i, step) -> "${i + 1}. $step\n" }
        }
    }
}
