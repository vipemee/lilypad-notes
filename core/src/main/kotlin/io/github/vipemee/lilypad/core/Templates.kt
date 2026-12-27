package io.github.vipemee.lilypad.core

/** The built-in notes to fill in. */
object Templates {
    /** [cursor] is where the writing starts. */
    class Filled(val text: String, val cursor: Int)

    /** A title, the ingredients as a list with its first item empty, then the recipe itself. */
    fun recipe(title: String, ingredients: String, steps: String): Filled {
        val start = "# $title\n\n## $ingredients\n\n- "
        return Filled("$start\n\n## $steps\n\n", start.length)
    }
}
