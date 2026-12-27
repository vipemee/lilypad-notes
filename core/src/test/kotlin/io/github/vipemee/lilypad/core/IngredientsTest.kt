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

    @Test fun aSelectionIsTakenAsItIs() {
        assertEquals(listOf("milk", "2 eggs"), Ingredients.selected("## Cream\n- milk\n- [x] 2 eggs\n"))
        assertEquals(listOf("salt", "pepper"), Ingredients.selected("salt\npepper"))
        assertEquals("- a\n- b", Ingredients.message(listOf("a", "b")))
    }
}
