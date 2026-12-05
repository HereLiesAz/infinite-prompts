package com.hereliesaz.infiniteprompts

import org.junit.Assert.*
import org.junit.Test

class LocalContentTest {
    @Test fun refusesTraversalAndOddPaths() {
        for (bad in listOf("", "/etc/passwd", "../x", "a/../../x", "a//b", "a/./b", "a\\b", "a\u0000b"))
            assertFalse(bad, LocalContent.safe(bad))
        assertTrue(LocalContent.safe("models/lfm3-9cda8fa/onnx/model_q4f16.onnx_data"))
    }

    @Test fun modulesAndWasmGetTheirMimeTypes() {
        assertEquals("text/javascript", LocalContent.mime("app.mjs"))
        assertEquals("text/javascript", LocalContent.mime("runtime/transformers.web.min.js"))
        assertEquals("application/wasm", LocalContent.mime("runtime/ort.wasm"))
        assertEquals("application/json", LocalContent.mime("manifest.webmanifest"))
        assertEquals("application/octet-stream", LocalContent.mime("models/x/model_q4f16.onnx_data"))
    }
}
