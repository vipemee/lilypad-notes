package io.github.vipemee.lilypad.core

import org.junit.Assert.assertEquals
import org.junit.Test

class IngredientsTest {
    @Test fun whatIsUnderTheHeadingAndItsSubHeadings() {
        val note = """---
title: Cake
---
# Cake
Some words.
## Ingrédients (6 personnes)
- 200 g de **farine**
- [ ] 3 [oeufs](eggs.md)
### Pour la [[cream|crème]]
Pour servir :
1. 20 cl de crème
![](cake.png)
* _sel_
## Préparation
- mix
"""
        assertEquals(listOf("200 g de farine", "3 oeufs", "20 cl de crème", "sel"), Ingredients.of(note))
    }

    @Test fun englishPlainLinesAndTables() {
        assertEquals(listOf("flour", "2 eggs"), Ingredients.of("## INGREDIENTS:\nflour\r\n\n2 eggs\n# Method\nstir\n"))
        assertEquals(listOf("flour : 200 g", "milk"), Ingredients.of("# Ingredients\n| what | how much |\n|---|---|\n| flour | 200 g |\n| milk |  |\n"))
    }

    @Test fun nothingWithoutSuchAHeading() {
        assertEquals(emptyList<String>(), Ingredients.of("# Shopping\n- milk\n```\n## Ingredients\n- not one\n```\n"))
        assertEquals(emptyList<String>(), Ingredients.of("## Ingredientsless\n- x\n"))
    }

    @Test fun nothingEmptyIsEverSent() {
        val recipe = Templates.recipe("Crêpes", "Ingrédients", "Recette")
        assertEquals("# Crêpes\n\n## Ingrédients\n\n- \n\n## Recette\n\n", recipe.text)
        assertEquals("\n\n## Recette\n\n", recipe.text.substring(recipe.cursor))
        assertEquals(emptyList<String>(), Ingredients.of(recipe.text))
        // The space after the dash may be trimmed by another program.
        for (empty in listOf("-", "- ", "*", "+ ", "1.", "- [ ]", "- [ ] ", "- [x]", "[ ]", "> -", "---", "***", "- **  **", "☐")) {
            assertEquals(empty, emptyList<String>(), Ingredients.of("## Ingredients\n\n$empty\n\n## Recipe\nstir\n"))
            assertEquals(empty, emptyList<String>(), Ingredients.selected(empty))
            assertEquals(empty, listOf("milk"), Ingredients.of("## Ingredients\n- milk\n$empty\n"))
            assertEquals(empty, listOf("flour", "2 eggs"), Ingredients.of("## Ingredients\n$empty\n\nflour\n2 eggs\n"))
        }
        val filled = recipe.text.substring(0, recipe.cursor) + "250 g de farine\n- " + recipe.text.substring(recipe.cursor)
        assertEquals(listOf("250 g de farine"), Ingredients.of(filled))
    }

    @Test fun aSelectionIsTakenAsItIs() {
        assertEquals(listOf("milk", "2 eggs"), Ingredients.selected("## Cream\n- milk\n- [x] 2 eggs\n"))
        assertEquals(listOf("salt", "pepper"), Ingredients.selected("salt\npepper"))
        assertEquals("- a\n- b", Ingredients.message(listOf("a", "b")))
    }
}
