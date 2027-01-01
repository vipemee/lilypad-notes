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

    @Test fun aRecipeIsANoteWithAnIngredientsHeading() {
        val recipes = listOf(
            "# Crêpes\n\n## Ingrédients (4 personnes)\n- lait\n", "**x**\r\n### 🛒 INGREDIENTS:\r\n", "---\ntitle: x\n---\n# Ingredient\n",
            Templates.recipe("Crêpes", "Ingrédients", "Recette", emptyList(), ""),
        )
        for (recipe in recipes) assertEquals(recipe, true, Ingredients.isRecipe(recipe))
        val others = listOf(
            "", "# Shopping\n- milk\n", "The ingredients:\n- milk\n", "- ingredients\n", "```\n## Ingredients\n```\n",
            "## Ingredientsless\n", "---\n# Ingredients\n---\ntext\n",
        )
        for (other in others) assertEquals(other, false, Ingredients.isRecipe(other))
    }

    @Test fun nothingEmptyIsEverSent() {
        assertEquals("# 🍽️ Crêpes\n\n## 🛒 Ingrédients\n\n\n## 🍳 Recette\n\n", Templates.recipe("Crêpes", "Ingrédients", "Recette", emptyList(), " \n"))
        // The space after the dash may be trimmed by another program.
        for (empty in listOf("-", "- ", "*", "+ ", "1.", "- [ ]", "- [ ] ", "- [x]", "[ ]", "> -", "---", "***", "- **  **", "☐")) {
            assertEquals(empty, emptyList<String>(), Ingredients.of("## Ingredients\n\n$empty\n\n## Recipe\nstir\n"))
            assertEquals(empty, emptyList<String>(), Ingredients.selected(empty))
            assertEquals(empty, listOf("milk"), Ingredients.of("## Ingredients\n- milk\n$empty\n"))
            assertEquals(empty, listOf("flour", "2 eggs"), Ingredients.of("## Ingredients\n$empty\n\nflour\n2 eggs\n"))
        }
    }

    @Test fun aRecipeIsWrittenAndReadBackWithItsQuantities() {
        val items = listOf(Ingredient("Farine", "250 g"), Ingredient("Sel"), Ingredient("Pâte : la meilleure", "un  peu"), Ingredient(" "), Ingredient("2 grosses tomates", "1 kg"))
        val note = Templates.recipe("Crêpes", "Ingrédients", "Recette", items, "Mélanger.\n\nCuire.\n")
        assertEquals(
            "# 🍽️ Crêpes\n\n## 🛒 Ingrédients\n\n- Farine : 250 g\n- Sel\n- Pâte - la meilleure : un peu\n- 2 grosses tomates : 1 kg\n\n## 🍳 Recette\n\n1. Mélanger.\n2. Cuire.\n",
            note,
        )
        val read = Ingredients.of(note).map { Ingredients.split(it) }
        assertEquals(listOf("Farine" to "250 g", "Sel" to "", "Pâte - la meilleure" to "un peu", "2 grosses tomates" to "1 kg"), read.map { it.name to it.quantity })
        assertEquals("- Farine × 250 g\n- Sel", Ingredients.message(read.take(2)))
    }

    @Test fun aRecipeSaysForHowManyItIs() {
        for (people in listOf("Pour 4 personnes", "For 4 people")) {
            val note = Templates.recipe("Crêpes", "Ingrédients", "Recette", listOf(Ingredient("Farine", "250 g")), "Cuire.", people)
            assertEquals("# 🍽️ Crêpes\n\n## 🛒 Ingrédients\n\n👥 **$people**\n\n- Farine : 250 g\n\n## 🍳 Recette\n\nCuire.\n", note)
            assertEquals(4, Servings.of(note))
            assertEquals(listOf("Farine : 500 g"), Ingredients.of(Servings.adapt(note, 4, 8, true)))
            assertEquals("no ingredient, even alone", emptyList<String>(), Ingredients.of(Templates.recipe("Crêpes", "Ingrédients", "Recette", emptyList(), "", people)))
        }
        for (one in listOf("Pour 1 personne", "For 1 person")) assertEquals(1, Servings.of(Templates.recipe("Thé", "Ingrédients", "Recette", emptyList(), "", one)))
        assertEquals(null, Servings.of(Templates.recipe("Thé", "Ingrédients", "Recette", emptyList(), "")))
    }

    /** The line of the people is never bought, with lines around it that are no list either. */
    @Test fun thePeopleAreNoIngredient() {
        for (people in listOf("👥 **Pour 4 personnes**", "For 1 person", "Pour 6 personnes :")) {
            assertEquals(people, listOf("farine", "2 parts de fromage"), Ingredients.of("## Ingrédients\n\n$people\n\nfarine\n2 parts de fromage\n"))
        }
    }

    @Test fun stepsAreNumberedUnlessTheyHaveTheirOwnMarks() {
        fun steps(text: String) = Templates.recipe("Crêpes", "Ingrédients", "Recette", emptyList(), text).substringAfter("Recette\n\n")
        assertEquals("1. Mélanger 3 œufs.\n2. **Cuire** 1 h.\n", steps("\n Mélanger 3 œufs.\r\n\r\n**Cuire** 1 h. \n"))
        assertEquals("200 g de farine suffisent.\n", steps("200 g de farine suffisent."))
        for (own in listOf("- Mélanger.\n- Cuire.", "1. Mélanger.\n2. Cuire.", "### Pâte\nMélanger.", "Mélanger.\n\n> Un conseil", "Cuire.\n![[photo.jpg]]")) {
            assertEquals("$own\n", steps(own))
        }
    }

    /** As recipes are written by hand. */
    @Test fun quantitiesAreTakenApart() {
        fun read(line: String) = Ingredients.split(Ingredients.of("## Ingredients\n- $line\n").single()).let { it.name to it.quantity }
        val lines = mapOf(
            "200 g de farine" to ("farine" to "200 g"),
            "150g sucre" to ("sucre" to "150g"),
            "360gr de haricots rouges" to ("haricots rouges" to "360gr"),
            "3 oeufs" to ("oeufs" to "3"),
            "2 grosses pommes" to ("grosses pommes" to "2"),
            "4 blancs d'œufs" to ("blancs d'œufs" to "4"),
            "1 c. à s. d’huile d’olive" to ("huile d’olive" to "1 c. à s."),
            "4 cuil. à soupe huile d'olive" to ("huile d'olive" to "4 cuil. à soupe"),
            "1cuillère à café d’extrait de vanille" to ("extrait de vanille" to "1cuillère à café"),
            "6c. à soupe de flocons d'avoine" to ("flocons d'avoine" to "6c. à soupe"),
            "2 c a soupe de sucre" to ("sucre" to "2 c a soupe"),
            "1 c-a-cafe de sel" to ("sel" to "1 c-a-cafe"),
            "4 C à S de crème fraîche" to ("crème fraîche" to "4 C à S"),
            "Cacao en poudre 4 c à s" to ("Cacao en poudre" to "4 c à s"),
            "2 gousse de vanilles" to ("vanilles" to "2 gousse"),
            "1/2 sachet d'agar agar" to ("agar agar" to "1/2 sachet"),
            "2.5 doses de vodka" to ("vodka" to "2.5 doses"),
            "12,5 cl + 25 cl d'eau" to ("eau" to "12,5 cl + 25 cl"),
            "70 g (environ 3,5 cuillères à soupe) de miel" to ("miel" to "70 g (environ 3,5 cuillères à soupe)"),
            "2 chorizo (1 fort 1 doux)" to ("chorizo (1 fort 1 doux)" to "2"),
            "1 jus de citron vert" to ("jus de citron vert" to "1"),
            "Un bouchon de rhum" to ("rhum" to "1 bouchon"),
            "Sucre 45 g" to ("Sucre" to "45 g"),
            "Crème liquide 20 cl" to ("Crème liquide" to "20 cl"),
            "Lait 10\\*2=20" to ("Lait" to "10*2=20"),
            "Pousse(s) de soja:200 g" to ("Pousse(s) de soja" to "200 g"),
            "Sucre (50 g)" to ("Sucre" to "50 g"),
            "Sel, poivre" to ("Sel, poivre" to ""),
            "Spaghetti (pour servir)" to ("Spaghetti (pour servir)" to ""),
            "7up" to ("7up" to ""),
            "2 noix" to ("noix" to "2"),
        )
        for ((line, expected) in lines) assertEquals(line, expected, read(line))
    }

    @Test fun theOtherRecipesAreProposed() {
        val notes = sequenceOf(
            "# Crêpes\n## Ingrédients\n- 250 g de farine\n- 3 œufs\n- 1 c. à s. d'huile d'olive\n",
            "# Cake\n## Ingrédients\n- Farine : 200 g\n- 3 oeufs\n- Olives vertes\n",
            "# Pain\n## Ingrédients\n- farine : 250 g\n- sel\n",
            "# Courses\n- 12 bougies\n",
        )
        val known = Ingredients.known(notes)
        assertEquals(listOf("farine", "œufs", "huile d'olive", "Olives vertes", "sel"), known.map { it.name })
        assertEquals(listOf("250 g", "200 g"), Ingredients.quantities(known, "Farine"))
        assertEquals(listOf("3"), Ingredients.quantities(known, "Oeuf"))
        assertEquals(emptyList<String>(), Ingredients.quantities(known, "sel"))
        assertEquals(listOf("Olives vertes", "huile d'olive"), Ingredients.propose(known, "Oli").map { it.name })
        assertEquals(listOf("œufs"), Ingredients.propose(known, "oe").map { it.name })
        assertEquals(5, Ingredients.propose(known, "").size)
    }

    @Test fun aSelectionIsTakenAsItIs() {
        assertEquals(listOf("milk", "2 eggs"), Ingredients.selected("## Cream\n- milk\n- [x] 2 eggs\n"))
        assertEquals(listOf("salt", "pepper"), Ingredients.selected("salt\npepper"))
        assertEquals("- a\n- b", Ingredients.message(listOf(Ingredient("a"), Ingredient("b"))))
    }
}
