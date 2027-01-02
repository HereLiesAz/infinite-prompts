package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class RecipeTest {
    private fun reply(content: String) = 200 to """{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive(content)}}}]}"""
    private val two = listOf(KeylessModel("a", "https://a", "m"), KeylessModel("b", "https://b", "m"))

    @Test fun defaultRoundTripsAndBansOnWordBoundaries() {
        assertEquals(Recipe(), Recipe.parse(Recipe().toJson()))
        val recipe = Recipe(banned = listOf("innocence"))
        assertTrue(recipe.bans("How Innocence ended."))
        assertFalse(recipe.bans("How innocences multiplied."))
    }

    @Test fun grammarUsesTheRecipe() {
        val families = GrammarData.families.associateWith { listOf("a changed <thing>") }
        val recipe = Recipe(rules = GrammarData.rules + families, lex = GrammarData.lex + ("thing" to listOf("pattern")))
        assertEquals("A changed pattern.", Grammar.generate("any", { 0.0 }, recipe = recipe).core)
    }

    @Test fun aRecipeThatCannotGenerateIsRefused() {
        val family = GrammarData.families.first()
        assertFailsWith<IllegalArgumentException> { Recipe.parse("""{"rules":{"$family":["<nothing>"]}}""") }
        assertFailsWith<IllegalArgumentException> { Recipe.parse("""{"rules":{"$family":["<$family>"]}}""") }
        assertFailsWith<IllegalArgumentException> { Recipe.parse("""{"script":"x"}""") }
    }

    @Test fun runawayExpansionIsRefused() {
        val family = GrammarData.families.first()
        val names = listOf("ka", "kb", "kc", "kd", "ke", "kf", "kg")
        val chain = names.zipWithNext().joinToString(",") { (key, next) -> "\"$key\":[\"" + "<$next>".repeat(20) + "\"]" }
        assertFailsWith<IllegalArgumentException> { Recipe.parse("""{"rules":{"$family":["<ka>"]},"lex":{$chain,"kg":["x"]}}""") }
    }

    @Test fun patternModeRefusesAnInstructionOnlyChange() = runTest {
        val rewriter = RecipeRewriter({ _, _ -> reply("""{"instruction":"warmer"}""") }, two)
        assertFailsWith<IllegalStateException> { rewriter.rewrite(Recipe(), "warmer", grammarOnly = true) }
        assertEquals("warmer", rewriter.rewrite(Recipe(), "warmer").recipe.instruction)
    }

    @Test fun storageKeepsOnlyChangesAndReorderingIsShown() {
        assertEquals("{}", Recipe().toStored())
        val recipe = Recipe(examples = Recipe().examples.reversed())
        assertEquals(recipe, Recipe.parse(recipe.toStored()))
        assertTrue("reordered" in Recipe().changes(recipe))
    }

    @Test fun rewriteMovesToTheNextModelAndSendsOnlyRecipeAndDirection() = runTest {
        val urls = ArrayList<String>()
        val rewriter = RecipeRewriter({ url, body ->
            urls.add(url); assertTrue("no innocence" in body)
            if (url.startsWith("https://a")) 429 to "" else reply("Sure:\n```json\n{\"banned\":[\"innocence\"]}\n```")
        }, two)
        val proposal = rewriter.rewrite(Recipe(), "no innocence")
        assertEquals(listOf("https://a/chat/completions", "https://b/chat/completions"), urls)
        assertEquals("b", proposal.model)
        assertEquals(listOf("innocence"), proposal.recipe.banned)
        assertFailsWith<IllegalStateException> { RecipeRewriter({ _, _ -> reply("no") }, two).rewrite(Recipe(), "x") }
    }

    @Test fun aProposalChangesNothingUntilAcceptedAndThenPersists() = runTest {
        val map = HashMap<String, String>()
        val store = object : KeyValueStore {
            override fun get(key: String) = map[key]
            override fun put(key: String, value: String) { map[key] = value }
        }
        val transport = object : WorkspaceTransport {
            override fun open(provider: String) {}
            override fun close() {}
            override fun lock() {}
            override fun check(requestId: String, provider: String) {}
            override fun send(requestId: String, provider: String, prompt: String) {}
            override fun setExpanded(expanded: Boolean) {}
        }
        fun controller() = PromptController(backgroundScope, transport, { "id" }, store) { 0.0 }
        val c = controller()
        c.proposeRecipe("no innocence", RecipeRewriter({ _, _ -> reply("""{"banned":["innocence"]}""") }, two))
        assertEquals(Recipe(), c.state.value.recipe)
        c.acceptProposal()
        assertEquals(listOf("innocence"), controller().state.value.recipe.banned)
        c.resetRecipe()
        assertEquals(Recipe(), controller().state.value.recipe)
    }
}
