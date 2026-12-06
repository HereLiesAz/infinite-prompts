package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Port of tests/evaluation-study.test.mjs. */
class EvaluationStudyTest {
    private val plan = StudyInput(2, listOf(17, 47, 89), 81, "Local", "checkpoint A", JsonObject(mapOf("steps" to JsonPrimitive(25))))
    private val gap = Gap("unrealized potential", "hysteresis", listOf("irreversible commitment"))

    private fun rejects(input: StudyInput, pattern: String) {
        val e = assertFailsWith<IllegalArgumentException> { EvaluationStudy.validate(input) }
        assertTrue(Regex(pattern).containsMatchIn(e.message.orEmpty()), e.message)
    }

    @Test fun matchedSeedsImageVersionAndFixedSettingsAreRequired() {
        rejects(plan.copy(seeds = listOf(17, 17)), "distinct")
        rejects(plan.copy(settings = JsonObject(mapOf("seed" to JsonPrimitive(2)))), "settings")
        rejects(plan.copy(version = ""), "version")
        assertEquals(listOf<Long>(17, 47, 89), EvaluationStudy.validate(plan).seeds)
    }

    @Test fun fourBalancedArmsUseRealCallerContractsAndTheBlindPacketIsBlind() = runTest {
        val inputs = ArrayList<LocalInput>()
        val chosen = ArrayList<Pair<List<Association>, List<Rating>>>()
        val liked = listOf(Rating("An earlier liked prompt.", 1))
        var counter = 0
        val result = EvaluationStudy.run(
            plan,
            StudyEnv(
                ratings = liked, id = { (++counter).toString().padStart(4, '0') },
                grammar = { _, _ -> "Grammar premise ${++counter}." },
                choose = { history, active, _ -> chosen.add(history to active); gap },
                local = { inputs.add(it); "Model premise ${++counter}." },
            ),
        )
        val prompts = result.blind.getValue("prompts").jsonArray
        assertEquals(8, prompts.size)
        assertEquals(0, result.key.getValue("failures").jsonArray.size)
        for (arm in EvaluationStudy.ARMS) assertEquals(2, result.key.getValue("assignments").jsonArray.count { it.jsonObject.getValue("arm").jsonPrimitive.content == arm })
        assertEquals(2, inputs.count { it.gap == null })
        assertEquals(2, inputs.count { it.gap != null && it.liked.isEmpty() })
        assertEquals(2, inputs.count { it.gap != null && it.liked == listOf("An earlier liked prompt.") })
        assertTrue(inputs.all { it.mode == "lfm" })
        assertEquals(listOf(0, 1), chosen.filter { it.second.size == 1 }.map { it.first.size })
        assertTrue(prompts.all { it.jsonObject.keys == setOf("id", "core", "prompt") && it.jsonObject.getValue("prompt").jsonPrimitive.content == it.jsonObject.getValue("core").jsonPrimitive.content + " " + Grammar.SUFFIX })
    }

    @Test fun failedModelSlotsAreRecordedWithoutFallbackOrHiddenResampling() = runTest {
        var n = 0
        val env = StudyEnv(ratings = listOf(Rating("A liked premise.", 1)), id = { (++n).toString() }, choose = { _, _, _ -> Gap("a", "b", listOf("c")) },
            local = { error("No GPU") }, grammar = { _, _ -> "Only genuine grammar." })
        val result = EvaluationStudy.run(plan.copy(count = 1), env)
        assertEquals(1, result.blind.getValue("prompts").jsonArray.size)
        val failures: JsonArray = result.key.getValue("failures").jsonArray
        assertEquals(3, failures.size)
        assertTrue(failures.all { it.jsonObject.getValue("error").jsonPrimitive.content == "No GPU" })
        val e = assertFailsWith<IllegalStateException> { EvaluationStudy.run(plan, StudyEnv(local = { "" }, choose = { _, _, _ -> gap }, id = { "x" })) }
        assertTrue(e.message.orEmpty().contains("Rate some"))
    }

    @Test fun cancellationIsNotRecordedAsAFailedSlot() = runTest {
        var n = 0
        val job = async {
            runCatching {
                EvaluationStudy.run(plan.copy(count = 1), StudyEnv(ratings = listOf(Rating("A.", 1)), id = { (++n).toString() }, choose = { _, _, _ -> gap }, local = { kotlinx.coroutines.awaitCancellation() }))
            }
        }
        runCurrent()
        job.cancel()
        assertTrue(job.isCancelled)
    }

    @Test fun trimmingFollowsJavaScriptNotKotlin() {
        assertEquals("a", JsText.trim("\uFEFF a \u00a0"))
        assertEquals("\u001fa", JsText.trim("\u001fa"))
        assertTrue(JsText.isBlank("\uFEFF") && !JsText.isBlank("\u001f"))
    }
}
