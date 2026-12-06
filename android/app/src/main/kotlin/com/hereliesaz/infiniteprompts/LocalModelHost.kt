package com.hereliesaz.infiniteprompts

import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the on-device model's lifecycle: verified install, then a native ONNX Runtime session behind the
 * shared [LocalGenerator]. Everything heavy runs off the main thread. Hands [PromptController.engine] a
 * working engine, or leaves it null with [status] saying why. There is no remote fallback.
 */
class LocalModelHost(private val scope: CoroutineScope, private val store: ModelStore, private val controller: PromptController) {
    private val _status = MutableStateFlow(if (store.installed()) "Local model installed." else "Local model not installed (about 900 MB).")
    val status: StateFlow<String> = _status
    private val _installed = MutableStateFlow(store.installed())
    val installed: StateFlow<Boolean> = _installed
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    @Volatile private var ort: OrtEngine? = null
    private val lock = Any()
    private var closed = false // guarded by lock; a session finishing after close is disposed, not published
    private val generation = kotlinx.coroutines.SupervisorJob(scope.coroutineContext[kotlinx.coroutines.Job])
    private val _loaded = MutableStateFlow(false)
    /** True once an engine is attached; an installed model that failed to load shows a retry. */
    val loaded: StateFlow<Boolean> = _loaded

    /** Load an already-installed model, e.g. at startup. */
    fun loadIfInstalled() { if (store.installed() && !_busy.value) scope.launch { load() } }

    /** Retry after a failed load (the files are already verified). */
    fun retryLoad() = loadIfInstalled()

    /** Download and verify (resumable), then load. Never starts a second install while one runs. */
    fun install() {
        if (_busy.value || !installing.compareAndSet(false, true)) return // one installer per process, across activity recreation
        _busy.value = true
        scope.launch {
            try {
                // The download cannot be interrupted, so the guard is released only when it has really stopped.
                var entered = false
                try { withContext(Dispatchers.IO) { entered = true; try { store.install { _status.value = it } } finally { installing.set(false) } } } finally { if (!entered) installing.set(false) }
                _installed.value = true
                load()
            } catch (e: Exception) {
                _status.value = "Model install failed: ${e.message ?: e.javaClass.simpleName}. It resumes where it stopped."
            } finally { _busy.value = false }
        }
    }

    private suspend fun load() {
        _busy.value = true
        try {
            _status.value = "Loading the local model…"
            val engine = withContext(Dispatchers.Default) {
                val tokenizer = Lfm3Tokenizer(store.file("tokenizer.json").readText())
                val session = OrtEngine(store.file("onnx/model_q4f16.onnx"))
                synchronized(lock) {
                    if (closed) { session.close(); throw kotlinx.coroutines.CancellationException("The local model host was closed.") }
                    controller.engine = null; _loaded.value = false
                    ort?.close(); ort = session
                }
                val generator = LocalGenerator(tokenizer, { session.decoder() }, { Random.nextDouble() })
                InferenceEngine { input, mode, seed -> withContext(generation + Dispatchers.Default) { generator.generate(input, mode, seed) } }
            }
            controller.engine = engine
            _loaded.value = true
            _status.value = "Local model ready."
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Throwable) {
            controller.engine = null; _loaded.value = false
            _status.value = "Local model could not load: ${e.message ?: e.javaClass.simpleName}"
        } finally { _busy.value = false }
    }

    /** Cancels any generation, then closes the session (which waits for an in-flight step). */
    private companion object { val installing = java.util.concurrent.atomic.AtomicBoolean(false) }

    fun close() {
        generation.cancel()
        synchronized(lock) { closed = true; controller.engine = null; _loaded.value = false; ort?.close(); ort = null }
    }
}
