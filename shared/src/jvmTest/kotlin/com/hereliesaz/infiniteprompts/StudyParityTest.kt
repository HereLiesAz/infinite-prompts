package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** The scripted study and the persisted-evidence cases, committed by tests/study-golden.test.mjs, must reproduce exactly. */
class StudyParityTest {
    private val golden = Json.parseToJsonElement(File("../tests/fixtures/study-golden.json").readText()).jsonObject

    private val gaps = listOf(
        Gap("a1", "r1", listOf("b1", "b2"), 0.5, "rev"),
        Gap("a2", "r2", listOf("b3"), 1.0, "rev"),
        Gap("a3", "r3", listOf("b4")),
    )

    private fun ratings(a: JsonArray) = a.map { Rating(it.jsonObject.getValue("core").jsonPrimitive.content, it.jsonObject.getValue("vote").jsonPrimitive.int) }

    @Test fun scriptedStudyMatchesTheJavaScriptPackets() = runTest {
        val study = golden.getValue("study").jsonObject
        val input = study.getValue("input").jsonObject
        val plan = StudyInput(
            input.getValue("count").jsonPrimitive.int, input.getValue("seeds").jsonArray.map { it.jsonPrimitive.long },
            input.getValue("seed").jsonPrimitive.long, input.getValue("provider").jsonPrimitive.content,
            input.getValue("version").jsonPrimitive.content, input.getValue("settings").jsonObject,
        )
        val associations = study.getValue("associations").jsonArray.map {
            val o = it.jsonObject
            Association(o.getValue("core").jsonPrimitive.content, o.getValue("anchor").jsonPrimitive.content, o.getValue("remote").jsonPrimitive.content, o.getValue("bridges").jsonArray.map { b -> b.jsonPrimitive.content })
        }
        var n = 0
        var calls = 0
        val result = EvaluationStudy.run(
            plan,
            StudyEnv(
                ratings = ratings(study.getValue("ratings").jsonArray), associations = associations, id = { "id" + (++n) },
                grammar = { rng, _ -> "Grammar premise " + (rng() * 400).toInt() + "." },
                choose = { _, _, rng -> gaps[(rng() * gaps.size).toInt()] },
                local = { x ->
                    calls++
                    if (calls == 5) error("No GPU")
                    "Model " + (x.gap?.let { it.anchor + it.bridges.size } ?: "plain") + " " + x.liked.size + x.rejected.size + " " + x.recent.size + " " + (calls / 3) + "."
                },
            ),
        )
        val expected = study.getValue("expected").jsonObject
        assertEquals(expected.getValue("blind"), result.blind)
        assertEquals(expected.getValue("key"), result.key)
    }

    @Test fun persistedEvidenceNormalizesAndEvolvesLikeJavaScript() {
        val ev = golden.getValue("evidence").jsonObject
        var state = DownloadEvidence.load(ev.getValue("messy"))
        assertEquals(ev.getValue("loaded"), DownloadEvidence.toJson(state))
        val prompt = "Third premise. " + Grammar.SUFFIX
        state = DownloadEvidence.recordDispatch(state, Dispatch("d6", "gemini", prompt))
        state = DownloadEvidence.recordDownload(state, DownloadRecord("y1", "new.png", 5))
        state = DownloadEvidence.attributeDownload(state, "y1", "d6")
        state = DownloadEvidence.attributeDownload(state, "x1", "nope")
        assertEquals(ev.getValue("after"), DownloadEvidence.toJson(state))
        val effective = DownloadEvidence.effectiveRatings(listOf(Rating("Third premise.", -1), Rating("Explicit.", 1)), state)
        assertEquals(ratings(ev.getValue("effective").jsonArray), effective)
    }
}
