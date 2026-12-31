package io.github.vipemee.lilypad.core

/** The built-in notes to fill in. */
object Templates {
    /**
     * A title, the ingredients as a list, then the recipe itself. [ingredients] and [steps] are the headings. [people]:
     * "For 4 people", as [Servings.of] reads it; above the heading, where it is never taken for an ingredient.
     */
    fun recipe(title: String, ingredients: String, steps: String, items: List<Ingredient>, text: String, people: String = ""): String {
        val list = items.map { Ingredients.line(it) }.filter { it.isNotEmpty() }.joinToString("") { "- $it\n" }
        return "# $title\n\n" + (if (people.isEmpty()) "" else "$people\n\n") + "## $ingredients\n\n$list\n## $steps\n\n" + text.trim().let { if (it.isEmpty()) "" else "$it\n" }
    }
}
