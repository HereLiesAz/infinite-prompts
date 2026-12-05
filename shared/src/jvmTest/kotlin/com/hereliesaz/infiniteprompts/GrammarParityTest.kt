package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The JavaScript grammar and feedback code remain until the web client moves over. Their seeded output,
 * committed in tests/fixtures/grammar-golden.json by tests/grammar-golden.test.mjs, must be reproduced
 * exactly: same premises, same families, bit-identical scores.
 */
class GrammarParityTest {
    private val golden = Json.parseToJsonElement(File("../tests/fixtures/grammar-golden.json").readText()).jsonObject

    private fun seeded(start: Long): Rng {
        var seed = start
        return { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; seed / 4294967296.0 }
    }

    private fun ratings(array: JsonArray) = array.map { Rating(it.jsonObject.getValue("core").jsonPrimitive.content, it.jsonObject.getValue("vote").jsonPrimitive.int) }

    @Test fun seededGenerationMatchesTheJavaScriptGoldenRuns() {
        val runs = golden.getValue("runs").jsonArray
        assertEquals(13, runs.size)
        for (run in runs.map { it.jsonObject }) {
            val family = run.getValue("family").jsonPrimitive.content
            val rng = seeded(run.getValue("seed").jsonPrimitive.int.toLong())
            val ratings = ratings(run.getValue("ratings").jsonArray)
            val growing = run["avoidGrowing"]?.jsonPrimitive?.booleanOrNull == true
            val history = ArrayList<String>()
            val out = run.getValue("out").jsonArray.map { it.jsonObject }
            for ((i, expected) in out.withIndex()) {
                val r = Grammar.generate(family, rng, history, ratings)
                if (growing) history.add(r.core)
                assertEquals(expected.getValue("core").jsonPrimitive.content, r.core, "$family seed ${run["seed"]} #$i")
                assertEquals(expected.getValue("family").jsonPrimitive.content, r.family, "$family #$i")
            }
        }
    }

    @Test fun preferenceScoresAreBitIdenticalToJavaScript() {
        val scores = golden.getValue("scores").jsonObject
        val score = Feedback.preferenceScorer(ratings(scores.getValue("ratings").jsonArray))
        val samples = scores.getValue("samples").jsonArray.map { it.jsonPrimitive.content }
        val values = scores.getValue("values").jsonArray.map { it.jsonPrimitive.double }
        assertEquals(values, samples.map(score))
    }
}
