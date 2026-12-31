package io.github.vipemee.lilypad.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ServingsTest {
    private fun under(line: String) = "# Cake\n\n## Ingrédients\n\n$line\n\n- 1 oeuf\n"

    @Test fun forHowManyAsPeopleWriteIt() {
        val said = mapOf(
            "Pour 4 personnes" to 4, "Pour 2 / 3 personnes" to 2, "Pour 20 portions" to 20, "Pour 6 croissants" to 6, "Pour 4" to 4, "**Pour 4 :**" to 4,
            "Personnes : 5" to 5, "Serves 4" to 4, "4 servings" to 4, "For 6 people" to 6, "4 pers." to 4, "Makes 12 cookies" to 12,
            "Pour environ 120g" to null, "Pour 120 g" to null, "Pour un moule de 10cm de large / 20cm de long" to null,
            "Pour un pudding de 2,5 kg." to null, "Pour 30 min de cuisson" to null, "" to null,
        )
        for ((line, expected) in said) assertEquals(line, expected, Servings.of(under(line)))
        assertEquals(6, Servings.of("## Ingrédients (6 personnes)\n- 1 oeuf\n"))
        assertEquals(10, Servings.of("# Feijoada pour 10 personnes\n\n## Ingrédients\n- 1 oeuf\n"))
        assertEquals("not from the preparation", null, Servings.of("## Ingrédients\n- 1 oeuf\n## Recette\nPour 8 tortillas\nPour 4 personnes\n"))
    }

    @Test fun theWholeRecipe() {
        val note = "---\ntitle: x\nservings: 4\n---\n# Crêpes pour 4 personnes\n\nVues en 2019.\n\n## Ingrédients (4 personnes)\n\n- 250 g de farine\n- [ ] 3 œufs\n" +
            "1. 50 cl de lait\n- Sel\n\n### Garniture\n\n| quoi | combien |\n|---|---|\n| sucre | 100 g |\n| citrons | 2 |\n\n## Recette\n\nMélanger 250 g de farine 10 min.\n"
        val expected = "---\ntitle: x\nservings: 4\n---\n# Crêpes pour 6 personnes\n\nVues en 2019.\n\n## Ingrédients (6 personnes)\n\n- 375 g de farine\n- [ ] 4 ½ œufs\n" +
            "1. 75 cl de lait\n- Sel\n\n### Garniture\n\n| quoi | combien |\n|---|---|\n| sucre | 150 g |\n| citrons | 3 |\n\n## Recette\n\nMélanger 250 g de farine 10 min.\n"
        assertEquals(expected, Servings.adapt(note, 4, 6, true))
        assertEquals(note, Servings.adapt(note, 4, 4, true))
        assertEquals(expected, Servings.adapt(note.replace("\n", "\r\n"), 4, 6, true))
        // What is sent to the list app is read from the adapted text.
        assertEquals(listOf("375 g", "4 ½", "75 cl", ""), Ingredients.of(Servings.adapt(note, 4, 6, true)).take(4).map { Ingredients.split(it).quantity })
    }

    /** Lines as they are found in hand-written recipes, for twice as many. */
    @Test fun twice() {
        val lines = mapOf(
            "200 g de **farine**" to "400 g de **farine**",
            "**200 g** de farine" to "**400 g** de farine",
            "Farine : 200 g" to "Farine : 400 g",
            "Œufs : 3" to "Œufs : 6",
            "Sucre 45 g" to "Sucre 90 g",
            "1kg de haricot noir" to "2kg de haricot noir",
            "360gr de haricots" to "720gr de haricots",
            "12,5 cl + 25 cl d'eau" to "25 cl + 50 cl d'eau",
            "2.5 doses de vodka" to "5 doses de vodka",
            "1/2 sachet d'agar agar" to "1 sachet d'agar agar",
            "1 1/2 cup milk" to "3 cup milk",
            "½ citron" to "1 citron",
            "2-3 oignons" to "4-6 oignons",
            "6c. à soupe de flocons" to "12c. à soupe de flocons",
            "150g sucre + 3 C a S d eau" to "300g sucre + 6 C a S d eau",
            "Cacao en poudre 4 c à s" to "Cacao en poudre 8 c à s",
            "70 g (environ 3,5 cuillères à soupe) de miel" to "140 g (environ 7 cuillères à soupe) de miel",
            "2 dattes dénoyautées, environ 20 g" to "4 dattes dénoyautées, environ 40 g",
            "2 chorizo (1 fort 1 doux)" to "4 chorizo (2 fort 2 doux)",
            "800g de palette de porc 1/2 sel" to "1600g de palette de porc 1/2 sel",
            "Un sachet de 8g de levure ou 20g de levure fraîche" to "2 sachet de 8g de levure ou 40g de levure fraîche",
            "2 boîtes de 400 g de tomates" to "4 boîtes de 400 g de tomates",
            "2 x 125 g de mozzarella" to "4 x 125 g de mozzarella",
            "Farine 170\\*2=340" to "Farine 680",
            "1 000 g de farine" to "2000 g de farine",
            "3 minces tranches de lard" to "6 minces tranches de lard",
            "1 hareng, 10 min au four" to "2 hareng, 10 min au four",
            "Oeufs 3" to "Oeufs 6",
            "farine type 55" to "farine type 55",
            "200 g de farine T55" to "400 g de farine T55",
            "100 g de chocolat à 70 %" to "200 g de chocolat à 70 %",
            "1 pâte de 23 cm" to "2 pâte de 23 cm",
            "2 L d'eau à 40°C" to "4 L d'eau à 40°C",
            "Pousse(s) de soja:200 g" to "Pousse(s) de soja:400 g",
            "3 [oeufs](eggs 2.md)" to "6 [oeufs](eggs 2.md)",
            "[[Pâte 2|pâte]]" to "[[Pâte 2|pâte]]",
            "7up" to "7up",
            "Sel, poivre" to "Sel, poivre",
        )
        for ((line, expected) in lines) assertEquals(line, "- $expected", Servings.line("- $line", 1, 2, true))
    }

    @Test fun roundedAsOneMeasures() {
        fun of(line: String, from: Int, to: Int, comma: Boolean = true) = Servings.line(line, from, to, comma)
        assertEquals("⅔ œuf", of("2 œufs", 3, 1).replace("œufs", "œuf"))
        assertEquals("1 ⅓ c. à s. d'huile", of("1 c. à s. d'huile", 3, 4))
        assertEquals("333 g de riz", of("250 g de riz", 3, 4))
        assertEquals("3,5 g de sel", of("7 g de sel", 4, 2))
        assertEquals("3.5 g of salt", of("7 g of salt", 4, 2, false))
        assertEquals("0,75 l de lait", of("1 l de lait", 4, 3))
        assertEquals("0,2 œuf", of("1 œuf", 5, 1))
        assertEquals("¾ sachet", of("¼ sachet", 1, 3))
    }

    @Test fun nothingBreaksIt() {
        for (line in listOf("", "-", "- 1/0 x", "999999999999999999999 g", "|", "| 1", "(((1", "1.", "½½", "1/2/3", "**", "un")) Servings.adapt("## Ingredients\n$line\n", 3, 7, false)
    }
}
