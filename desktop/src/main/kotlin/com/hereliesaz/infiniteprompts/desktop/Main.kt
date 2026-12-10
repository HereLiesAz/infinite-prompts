@file:OptIn(ExperimentalComposeUiApi::class) // DialogModalityType / WindowDecoration: the only way to open a modeless owned window

package com.hereliesaz.infiniteprompts.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogModalityType
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberDialogState
import androidx.compose.ui.window.rememberWindowState
import com.hereliesaz.infiniteprompts.PromptController
import dev.datlag.kcef.KCEF
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the embedded Chromium is doing: it is downloaded once, on first launch, into the app's data directory. */
private sealed interface BrowserState {
    data class Preparing(val percent: Float) : BrowserState
    data class Failed(val reason: String) : BrowserState
    data object RestartRequired : BrowserState
    data class Ready(val host: BrowserHost, val controller: PromptController) : BrowserState
}

fun main() = application {
    val data = remember { AppDirs.current().also { it.mkdirs() } }
    var state by remember { mutableStateOf<BrowserState>(BrowserState.Preparing(0f)) }
    val scope = rememberCoroutineScope() // Swing main dispatcher: the UI thread
    val windowState = rememberWindowState(size = DpSize(1280.dp, 860.dp))

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            KCEF.init(
                builder = {
                    val chromiumDir = File(data, "chromium")
                    installDir(chromiumDir)
                    download { github { release() } }
                    progress {
                        onDownloading { state = BrowserState.Preparing(it.coerceAtLeast(0f)) }
                        onInitialized {
                            val composer = BrowserHost::class.java.getResourceAsStream("/web/composer.js")?.use { String(it.readBytes(), Charsets.UTF_8) }
                            if (composer == null) { state = BrowserState.Failed("The composer adapters are missing from this build."); return@onInitialized }
                            scope.launch {
                                val client = KCEF.newClient()
                                lateinit var controller: PromptController
                                val host = BrowserHost(client, composer, scope, File(System.getProperty("user.home"), "Downloads")) { controller.workspace.onEvent(it) }
                                controller = PromptController(scope, host.session, { UUID.randomUUID().toString() }, FilePreferencesStore(File(data, "preferences.json"))) { Random.nextDouble() }
                                runCatching { controller.workspace.open(controller.state.value.provider) }
                                    .onFailure { controller.report("Could not open the provider: ${it.message ?: it.javaClass.simpleName}. Choose one and select Open provider.") }
                                state = BrowserState.Ready(host, controller)
                            }
                        }
                    }
                    settings {
                        cachePath = File(data, "profile").absolutePath // cookies and sign-in persist here
                        val helper = File(chromiumDir, "jcef_helper")
                        if (helper.exists()) {
                            browserSubProcessPath = helper.absolutePath
                            resourcesDirPath = chromiumDir.absolutePath
                            localesDirPath = File(chromiumDir, "locales").absolutePath
                        }
                    }
                },
                onError = { state = BrowserState.Failed(it?.message ?: "The embedded browser could not start.") },
                onRestartRequired = { state = BrowserState.RestartRequired },
            )
        }
    }

    Window(
        onCloseRequest = {
            (state as? BrowserState.Ready)?.host?.dispose()
            runCatching { KCEF.disposeBlocking() }
            exitApplication()
        },
        state = windowState,
        title = "Infinite Prompts",
    ) {
        InfinitePromptsTheme {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                when (val s = state) {
                    is BrowserState.Preparing -> Message("Preparing the embedded browser (first launch only)…", s.percent.takeIf { it > 0f }?.let { it / 100f })
                    is BrowserState.Failed -> Message("The embedded browser could not start: ${s.reason}", null)
                    BrowserState.RestartRequired -> Message("Restart Infinite Prompts to finish installing the embedded browser.", null)
                    is BrowserState.Ready -> {
                        val ws by s.controller.workspace.state.collectAsState()
                        val scopeUi = rememberCoroutineScope()
                        Column(Modifier.fillMaxSize()) {
                            ProviderBar(s.controller, onConfirm = { scopeUi.launch { s.controller.workspace.confirm() } })
                            SwingPanel(factory = { s.host.browser.uiComponent }, modifier = Modifier.weight(1f).fillMaxWidth())
                        }
                        // The panel floats over the browser in its own window, owned by this one; the browser (a native
                        // Chromium surface) cannot be drawn over from inside Compose. Hiding it returns the whole page to the site.
                        // Modeless, so the provider page and ProviderBar stay usable while the panel is up.
                        // Shown from launch (locked until sign-in is confirmed) per the first-screen invariant.
                        if (ws.expanded) {
                            val panelHeight = (windowState.size.height.value * PANEL_FRACTION).dp
                            val panel = rememberDialogState(
                                position = WindowPosition(windowState.position.x, windowState.position.y + windowState.size.height - panelHeight),
                                size = DpSize(windowState.size.width, panelHeight),
                            )
                            LaunchedEffect(windowState.position, windowState.size) {
                                val h = (windowState.size.height.value * PANEL_FRACTION).dp
                                panel.size = DpSize(windowState.size.width, h)
                                panel.position = WindowPosition(windowState.position.x, windowState.position.y + windowState.size.height - h)
                            }
                            DialogWindow(onCloseRequest = { s.controller.workspace.togglePanel() }, state = panel, title = "Prompts", decoration = WindowDecoration.Undecorated(), resizable = false, modalityType = DialogModalityType.Modeless) {
                                InfinitePromptsTheme { PromptPanel(s.controller, onExport = ::export, scope = scope, modifier = Modifier.fillMaxSize()) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val PANEL_FRACTION = 0.45f

@Composable
private fun Message(text: String, progress: Float?) {
    Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = MaterialTheme.colorScheme.onBackground)
        if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.padding(top = 16.dp).fillMaxWidth(0.5f), color = Color(0xFFE8E8E8))
    }
}

/** Favorites go to a file the user picks; nothing is uploaded by the app itself. Returns a failure message, or null. */
private fun export(name: String, text: String): String? {
    if (!Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$").matches(name)) return "Export failed: invalid file name."
    if (text.length > 5_000_000) return "Export failed: the list is too large to export."
    val dialog = FileDialog(null as Frame?, "Export favorites", FileDialog.SAVE).apply { file = name; isVisible = true }
    val chosen = dialog.file ?: return null // cancelled
    return try { File(dialog.directory, chosen).writeText(text); null } catch (e: IOException) { "Export failed: ${e.message ?: "could not write the file"}." }
}
