package com.hereliesaz.infiniteprompts

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer

/** IEEE half to single precision. Logits arrive as fp16 from the pinned q4f16 graph. */
internal object Fp16 {
    fun toFloat(h: Short): Float {
        val bits = h.toInt() and 0xFFFF
        val sign = if (bits and 0x8000 != 0) -1f else 1f
        val exp = (bits shr 10) and 0x1F
        val frac = bits and 0x3FF
        return when (exp) {
            0 -> sign * frac * (1f / 16384f / 1024f) // subnormal: frac * 2^-24
            0x1F -> if (frac == 0) sign * Float.POSITIVE_INFINITY else Float.NaN
            else -> sign * (1f + frac / 1024f) * Math.pow(2.0, (exp - 15).toDouble()).toFloat()
        }
    }
}

/**
 * Native ONNX Runtime session over the pinned LFM3 q4f16 graph (onnxruntime-android 1.30.0 is the only
 * version verified to load it; see docs/ANDROID.md). Opening is expensive; [decoder] is cheap and gives
 * each generation attempt its own zeroed state.
 *
 * Unverified off-device: ARM execution, speed and memory. Everything here follows the spike on x86.
 */
class OrtEngine(modelFile: File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(modelFile.absolutePath, OrtSession.SessionOptions())
    private val convLayers = session.inputNames.filter { it.startsWith("past_conv.") }.map { it.substringAfter('.').toInt() }
    private val attentionLayers = session.inputNames.filter { it.endsWith(".key") && it.startsWith("past_key_values.") }.map { it.split('.')[1].toInt() }

    init { require(convLayers.isNotEmpty() && attentionLayers.isNotEmpty()) { "Unexpected model inputs: ${session.inputNames}" } }

    fun decoder(): Decoder = OrtDecoder()

    override fun close() { session.close() }

    private inner class OrtDecoder : Decoder {
        private val state = HashMap<String, OnnxTensor>() // past_* inputs for the next call
        private var last: OrtSession.Result? = null // owns the tensors in [state] after the first call
        private val initial = ArrayList<OnnxTensor>() // zero state we allocated; closed once real state replaces it
        private var total = 0L

        init {
            val zeros = ByteBuffer.allocateDirect(CONV_ROWS * HIDDEN * 2).order(ByteOrder.nativeOrder())
            for (l in convLayers) state["past_conv.$l"] = OnnxTensor.createTensor(env, zeros.duplicate(), longArrayOf(1, CONV_ROWS.toLong(), HIDDEN.toLong()), OnnxJavaType.FLOAT16).also(initial::add)
            for (l in attentionLayers) for (kv in listOf("key", "value")) {
                state["past_key_values.$l.$kv"] = OnnxTensor.createTensor(env, ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()), longArrayOf(1, KV_HEADS, 0, HEAD_DIM), OnnxJavaType.FLOAT16).also(initial::add)
            }
        }

        private fun run(ids: IntArray): FloatArray {
            total += ids.size
            val inputs = HashMap<String, OnnxTensor>(state)
            val extra = ArrayList<OnnxTensor>()
            try {
                extra += OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(ids.size) { ids[it].toLong() }), longArrayOf(1, ids.size.toLong()))
                extra += OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(total.toInt()) { 1L }), longArrayOf(1, total))
                extra += OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(1L)), longArrayOf())
                inputs["input_ids"] = extra[0]; inputs["attention_mask"] = extra[1]; inputs["num_logits_to_keep"] = extra[2]
                val result = session.run(inputs)
                val logits = (result.get("logits").get() as OnnxTensor).byteBuffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                val out = FloatArray(logits.remaining()) { Fp16.toFloat(logits.get(it)) }
                // The present_* outputs become the next call's past_* inputs; the previous owner can now go.
                for (l in convLayers) state["past_conv.$l"] = result.get("present_conv.$l").get() as OnnxTensor
                for (l in attentionLayers) for (kv in listOf("key", "value")) state["past_key_values.$l.$kv"] = result.get("present.$l.$kv").get() as OnnxTensor
                last?.close()
                initial.forEach { it.close() }; initial.clear()
                last = result
                return out
            } finally { extra.forEach { it.close() } }
        }

        override fun prefill(ids: IntArray): FloatArray = run(ids)
        override fun step(id: Int): FloatArray = run(intArrayOf(id))

        override fun close() {
            last?.close(); last = null
            initial.forEach { it.close() }; initial.clear()
            state.clear()
        }
    }

    private companion object {
        const val CONV_ROWS = 6
        const val HIDDEN = 2048
        const val KV_HEADS = 4L
        const val HEAD_DIM = 128L
    }
}
