package com.delphi.delphitools.tools.turbonerd

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** dt-ios RecipeEngine.selfCheck and RecipeScale.selfCheck, and the web's recipe tests. */
class RecipeEngineTest {
    private val asset = JSONObject(File("src/main/assets/recipe-examples.json").readText())
    private val sample = RecipeEngine.parse(asset.getString("sample"))
    private val written = RecipeDisplay.Written

    private fun render(text: String) = RecipeEngine.render(RecipeEngine.parse(text), 1.0, written)
    private fun kinds(text: String) = RecipeEngine.syntaxLines(text).map { runs -> runs.map { it.text to it.kind } }

    @Test
    fun selfCheck() {
        val recipe = RecipeEngine.parse(
            """
            title: Toast
            serves: 2 people

            > Heat the grill

            grill | 2 min
            - bread: 2 slices / cut | thick
            = toast

            spread
            @ toast
            - butter: 1 Tbsp
            x crumbs
            """.trimIndent(),
        )
        assertEquals("Toast", recipe.title)
        assertEquals(2.0, recipe.serves!!, 0.0)
        assertEquals(listOf("Heat the grill"), recipe.banners)
        assertEquals(emptyList<RecipeProblem>(), recipe.problems)
        val rendered = RecipeEngine.render(recipe, 2.0, RecipeDisplay.Metric)
        assertEquals(listOf(RecipeListed("bread", "4 slices"), RecipeListed("butter", "30 ml")), rendered.ingredients)
        assertEquals(4 to 3, rendered.grid.cols to rendered.grid.rows)
        assertEquals(listOf(RecipeProblem(1, RecipeProblem.Kind.NoStepAbove)), RecipeEngine.parse("- salt").problems)
        assertEquals(listOf(RecipeProblem(1, RecipeProblem.Kind.UnusedChain)), RecipeEngine.parse("a\n\nb").problems)
        assertEquals("  - oil: 1 Tbsp / heat", RecipeEngine.syntaxLines("  - oil: 1 Tbsp / heat")[0].joinToString("") { it.text })
        assertEquals(RecipeRun.Kind.Step, RecipeEngine.syntaxLines("title: x\nfry\ntitle: y")[2][0].kind)
        for (line in listOf("title: Bread\r", "title: x\u2028")) {
            val runs = RecipeEngine.syntaxLines(line)[0]
            assertEquals(line, runs.joinToString("") { it.text })
            assertEquals(RecipeRun.Kind.Meta, runs[0].kind)
        }
        assertEquals(RecipeRun.Kind.Step, RecipeEngine.syntaxLines("title: a\u2028b")[0][0].kind)
    }

    @Test
    fun parsesQuantities() {
        fun parsed(text: String) = RecipeScale.parseQuantity(text)
        assertEquals(RecipeScale.Quantity(1.5, unit = "lb", rest = "firm tomatoes"), parsed("1½ lb firm tomatoes"))
        assertEquals(RecipeScale.Quantity(1.5, unit = "cup", rest = "flour"), parsed("1 1/2 cups flour"))
        assertEquals(RecipeScale.Quantity(200.0, unit = "g", rest = "spaghetti"), parsed("200g spaghetti"))
        assertEquals(RecipeScale.Quantity(2.0, 3.0, rest = "cloves garlic"), parsed("2-3 cloves garlic"))
        assertNull(parsed("pinch of salt"))
        assertEquals(listOf("½", "1¾", "⅓", "2.45"), listOf(0.5, 1.75, 0.333, 2.45).map(RecipeScale::formatAmount))
    }

    @Test
    fun scalesAndConverts() {
        fun check(text: String, factor: Double, display: RecipeDisplay, wanted: String) =
            assertEquals(text, wanted, RecipeScale.scaleIngredient(text, factor, display))
        check("200 g spaghetti", 2.0, written, "400 g spaghetti")
        check("2 cloves garlic", 1.5, RecipeDisplay.Metric, "3 cloves garlic")
        check("1 cup flour", 1.0, RecipeDisplay.Metric, "240 ml flour")
        check("1 lb beef", 1.0, RecipeDisplay.Metric, "455 g beef")
        check("500 g beef", 1.0, RecipeDisplay.Imperial, "1⅛ lb beef")
        check("60 ml milk", 1.0, RecipeDisplay.Imperial, "¼ cup milk")
        check("2-3 Tbsp oil", 2.0, RecipeDisplay.Metric, "60–90 ml oil")
        check("½ cup + 2 Tbsp sugar", 1.5, written, "¾ cup + 3 Tbsp sugar")
        check("1 ½ cup flour", 2.0, written, "3 cups flour")
        check("1,000 g flour", 1.0, written, "1000 g flour")
        check("2 T butter", 1.0, RecipeDisplay.Metric, "30 ml butter")
        check("3 large eggs", 1.5, written, "4½ large eggs")
        check("2 l stock", 1.0, RecipeDisplay.Imperial, "2 quarts stock")
        check("2-3 cups", 2.0, RecipeDisplay.Metric, "0.96–1.4 l")
        assertNotEquals("0 oz salt", RecipeScale.scaleIngredient("1 g salt", 1.0, RecipeDisplay.Imperial))
    }

    @Test
    fun convertsProse() {
        fun check(text: String, display: RecipeDisplay, wanted: String) = assertEquals(text, wanted, RecipeScale.convertProse(text, display))
        check("bake 350°F 30 min", RecipeDisplay.Metric, "bake 175°C 30 min")
        check("bake 180°C", RecipeDisplay.Imperial, "bake 355°F")
        check("8x8-inch pan", RecipeDisplay.Metric, "20×20 cm pan")
        check("23 cm tin", RecipeDisplay.Imperial, "9 in tin")
        check("rest 10 in the fridge", RecipeDisplay.Metric, "rest 10 in the fridge")
        check("cut 1/2 inch cubes", RecipeDisplay.Metric, "cut 1½ cm cubes")
        check("bake 350°F (175°C)", RecipeDisplay.Metric, "bake 350°F (175°C)")
        check("roll to 3 mm", RecipeDisplay.Imperial, "roll to ⅛ in")
    }

    @Test
    fun addsQuantities() {
        assertEquals("2¼ cups", RecipeScale.addQuantities(listOf("1 cup + 2 Tbsp"), 2.0, written))
        assertEquals("2⅛ cups", RecipeScale.addQuantities(listOf("1 cup + 2 Tbsp", "1 cup"), 1.0, written))
        assertEquals("4–6 cloves", RecipeScale.addQuantities(listOf("1-2 cloves", "1 cloves"), 2.0, written))
        assertEquals("3.53–7 oz", RecipeScale.addQuantities(listOf("100-200 g"), 1.0, RecipeDisplay.Imperial))
    }

    @Test
    fun namesResolveBackwardsOnce() {
        val twice = RecipeEngine.parse("mix\n- flour\n= dough\n\nbake\n@ dough\n\nserve\n@ dough")
        assertTrue("a second use links", twice.root!!.inputs.single() is RecipeInput.Reference)
        val forwards = RecipeEngine.parse("bake\n@ dough\n\nmix\n- flour\n= dough")
        assertEquals(listOf("Unknown name: dough", "Unused chain"), forwards.problems.map { it.message })
        assertEquals(listOf(1, 2, 3, 4), RecipeEngine.parse("- oil\n@ x\nx spent\n= name").problems.map { it.line })
        assertEquals("xanthan gum", RecipeEngine.parse("boil\n- water\nxanthan gum").root!!.label)
    }

    @Test
    fun laysOutTheSample() {
        val grid = RecipeEngine.layout(sample.root, 1.0, written)
        fun at(row: Int, col: Int) = grid.cells.first { it.row == row && it.col == col }
        assertEquals(9 to 6, grid.rows to grid.cols)
        assertEquals("200 g spaghetti", at(0, 0).text)
        assertEquals(listOf("boil", "drain", "toss", "loosen", "serve"), (1..5).map { at(0, it).text })
        assertEquals(listOf(2, 3, 9), listOf(at(0, 1).rows, at(2, 2).rows, at(0, 5).rows))
        assertEquals(listOf("most of the water"), at(0, 2).discard)
        assertEquals("3 Tbsp", RecipeEngine.ingredients(sample.root, 1.0, written).first { it.name == "olive oil" }.amount)
    }

    @Test
    fun exports() {
        val marked = render(asset.getString("sample").replace("serve\n- parmesan", "> have a little <dance>\nserve\n- parmesan"))
        val text = RecipeEngine.text(marked)
        for (part in listOf("olive oil: 3 Tbsp", "1. have a little <dance>", "(1) serve", "✕ most of the water", "↩ pasta water")) {
            assertTrue(part, part in text)
        }
        val html = RecipeEngine.html(marked)
        for (part in listOf(
            "<caption>Aglio e olio</caption>", "1. have a little &lt;dance&gt;", "<span class=\"l\">boil</span><br><span class=\"d\">9 min</span>",
            "<span class=\"n\">[pasta water]</span>", "class=\"banner\"",
        )) assertTrue(part, part in html)
        val page = RecipeEngine.printable(marked)
        assertTrue("<title>Aglio e olio</title>" in page && html in page)
        assertTrue("<title>Recipe</title>" in RecipeEngine.printable(render("boil\n- water")))
    }

    @Test
    fun coloursByRole() {
        val (step, ingredient, reference, discard, name) = kinds(
            "fry | 2 min\n- garlic: 2 cloves / slice\n@ sauce | ¼ cup\nx the water\n= pasta water",
        )
        assertEquals(listOf("fry " to RecipeRun.Kind.Step, "|" to RecipeRun.Kind.Mark, " 2 min" to RecipeRun.Kind.Detail), step)
        assertEquals(
            listOf(
                "-" to RecipeRun.Kind.Mark, " garlic" to RecipeRun.Kind.Ingredient, ":" to RecipeRun.Kind.Mark,
                " 2 cloves" to RecipeRun.Kind.Quantity, " / " to RecipeRun.Kind.Mark, "slice" to RecipeRun.Kind.Step,
            ),
            ingredient,
        )
        assertEquals(" sauce " to RecipeRun.Kind.Name, reference[1])
        assertEquals(" the water" to RecipeRun.Kind.Discard, discard[1])
        assertEquals(" pasta water" to RecipeRun.Kind.Name, name[1])
        assertEquals("a step may start with a pipe", RecipeRun.Kind.Step, kinds("| a\ntitle: b")[1][0].second)
    }

    @Test
    fun examplesParseCleanAndCoverTheirGrid() {
        val examples = asset.getJSONArray("examples")
        for (index in 0 until examples.length()) {
            val example = examples.getJSONObject(index)
            val id = example.getString("id")
            val text = example.getString("text")
            val recipe = RecipeEngine.parse(text)
            assertEquals(id, emptyList<RecipeProblem>(), recipe.problems)
            assertEquals(example.getString("name"), recipe.title)
            assertEquals(text, RecipeEngine.syntaxLines(text).joinToString("\n") { runs -> runs.joinToString("") { it.text } })
            for (display in RecipeDisplay.entries) {
                val grid = RecipeEngine.render(recipe, 2.5, display).grid
                val covered = grid.cells.flatMap { c -> (c.row until c.row + c.rows).flatMap { r -> (c.col until c.col + c.cols).map { r to it } } }
                assertEquals(id, grid.rows * grid.cols, covered.size)
                assertEquals(id, covered.size, covered.toSet().size)
            }
        }
    }
}
