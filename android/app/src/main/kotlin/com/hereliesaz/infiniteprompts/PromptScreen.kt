package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import kotlinx.coroutines.launch

private val Ink = Color(0xFF191919)
private val Paper = Color(0xFFE8E8E8)
private val Ash = Color(0xFF8A8A8A)

/** Monochromatic and dark, as the product is. */
@Composable
fun InfinitePromptsTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = Paper, onPrimary = Ink, background = Ink, onBackground = Paper, surface = Color(0xFF222222), onSurface = Paper, surfaceVariant = Color(0xFF2B2B2B), onSurfaceVariant = Ash, outline = Ash),
    content = content,
)

/**
 * The live provider page fills the window; the prompt panel floats over it and can be hidden. Compose and the
 * WebView are siblings in one window, so touches outside the panel reach the site. Nothing here sends
 * anything by itself: every send is a button the user presses, through [PromptController.send].
 */
@Composable
fun PromptScreen(controller: PromptController, model: LocalModelHost, study: StudyController, providerView: WebView, onShare: (String, String) -> String?) {
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val scope = rememberCoroutineScope()
    // Detent (hidden, peek, half, full) is a view concern only: it never changes what the panel may send, so it is available from launch.
    val sheet = remember { SheetController() }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            ProviderBar(prompt, ws, controller, sheet.detent != SheetDetent.HIDDEN, onTogglePanel = sheet::toggle, onConfirm = { scope.launch { controller.workspace.confirm() } })
            AndroidView(factory = { providerView }, modifier = Modifier.weight(1f).fillMaxWidth().testTag("provider-web"))
        }
        // The panel is on screen from launch. While locked (no confirmed sign-in) every send control is disabled;
        // PromptController.send also refuses without an unlocked workspace session, so this is presentation, not the gate.
        SheetHost(sheet, Modifier.fillMaxSize()) { detent ->
            if (detent == SheetDetent.PEEK) Text(controller.statusLine(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp).testTag("peek-status"))
            else PromptPanel(prompt, ws, controller, model, study, scope, onShare)
        }
    }
}

@Composable
private fun ProviderBar(prompt: PromptState, ws: WorkspaceState, controller: PromptController, panelShown: Boolean, onTogglePanel: () -> Unit, onConfirm: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.testTag("provider-bar")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.testTag("provider")) { Text(Providers.get(prompt.provider)?.name ?: prompt.provider) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        for (p in Providers.all.values) DropdownMenuItem(text = { Text(p.name) }, onClick = { menu = false; controller.setProvider(p.id) })
                    }
                }
                if (ws.provider == null) Button(onClick = { runCatching { controller.workspace.open(prompt.provider) }.onFailure { controller.workspace.closeBrowser() } }) { Text("Open provider") }
                else TextButton(onClick = { controller.workspace.closeBrowser() }, enabled = ws.closeEnabled) { Text("Close") }
                if (ws.provider != null && !ws.authorized) Button(onClick = onConfirm, enabled = ws.confirmEnabled) { Text("I have signed in") }
                TextButton(onClick = onTogglePanel, modifier = Modifier.testTag("toggle-panel")) { Text(if (panelShown) "Hide prompts" else "Show prompts") }
            }
            Text(controller.statusLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { contentDescription = "Status" })
        }
    }
}

@Composable
private fun PromptPanel(prompt: PromptState, ws: WorkspaceState, controller: PromptController, model: LocalModelHost, study: StudyController, scope: kotlinx.coroutines.CoroutineScope, onShare: (String, String) -> String?) {
    var familyMenu by remember { mutableStateOf(false) }
    val locked = !ws.authorized
    // The sheet owns the surface and height; the handle drags it shorter while the sign-in form above needs room.
    run {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp).testTag("prompt-panel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (locked) Text("Locked: sign in on the site above, then select \"I have signed in\". Nothing is sent until then.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("locked-note"))
            Text("A GENERATOR OF UNRESOLVED PREMISES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mechanism", style = MaterialTheme.typography.labelMedium)
                Box {
                    OutlinedButton(onClick = { familyMenu = true }, enabled = prompt.mode != "lfm") { Text(prompt.family.replaceFirstChar { it.uppercase() }) }
                    DropdownMenu(expanded = familyMenu, onDismissRequest = { familyMenu = false }) {
                        for (f in listOf("any") + Grammar.families) DropdownMenuItem(text = { Text(f.replaceFirstChar { it.uppercase() }) }, onClick = { familyMenu = false; controller.setFamily(f) })
                    }
                }
            }
            ModelSection(prompt, controller, model)
            OutlinedTextField(value = prompt.premise, onValueChange = controller::setPremise, label = { Text("Premise") }, minLines = 3, modifier = Modifier.fillMaxWidth().testTag("premise"))
            Text(Grammar.SUFFIX, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { controller.send(generateNew = true) } }, enabled = !prompt.sending && !locked) { Text("Generate & send") }
                OutlinedButton(onClick = { scope.launch { controller.send(generateNew = false) } }, enabled = !prompt.sending && !locked) { Text("Send current prompt") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = controller::toggleFavorite) { Text(if (prompt.favorited) "★ Favorited" else "☆ Favorite") }
                Toggle("+", "Like prompt", prompt.vote == 1) { controller.vote(1) }
                Toggle("−", "Dislike prompt", prompt.vote == -1) { controller.vote(-1) }
            }
            DownloadsSection(prompt, controller)
            FavoritesSection(prompt, controller, onShare)
            StudySection(controller, study, scope, onShare)
        }
    }
}

@Composable
private fun ModelSection(prompt: PromptState, controller: PromptController, model: LocalModelHost) {
    val installed by model.installed.collectAsState()
    val busy by model.busy.collectAsState()
    val status by model.status.collectAsState()
    val loaded by model.loaded.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Source", style = MaterialTheme.typography.labelMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        Toggle("Grammar", "Generate from the grammar, instantly", prompt.mode == "pattern") { controller.setMode("pattern") }
        Toggle("Graph + model", "Graph and on-device model", prompt.mode == "lfm") { controller.setMode("lfm") }
        Toggle("Hybrid", "Graph and grammar hybrid with the on-device model", prompt.mode == "hybrid") { controller.setMode("hybrid") }
        Toggle("Adaptive", "Adaptive graph hybrid with the on-device model", prompt.mode == "adaptive") { controller.setMode("adaptive") }
    }
    if (prompt.mode != "pattern") {
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!installed) OutlinedButton(onClick = model::install, enabled = !busy) { Text("Install model") }
        else if (!loaded) OutlinedButton(onClick = model::retryLoad, enabled = !busy) { Text("Load model") }
    }
}

@Composable
private fun Toggle(label: String, description: String, selected: Boolean, onClick: () -> Unit) {
    val colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors()
    if (selected) Button(onClick = onClick, colors = colors, modifier = Modifier.semantics { contentDescription = "$description, selected" }) { Text(label) }
    else OutlinedButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) { Text(label) }
}

@Composable
private fun DownloadsSection(prompt: PromptState, controller: PromptController) {
    val state = prompt.evidence
    val pending = state.downloads.count { it.attribution == null }
    Text("Downloaded images", style = MaterialTheme.typography.titleSmall)
    Text("${state.downloads.size} completed image-download candidates · $pending unlinked. Select the actual originating prompt for each generated image; unlinked files and repeated saves do not inflate preferences.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    for (item in state.downloads) {
        var menu by remember(item.id) { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${item.filename} (${item.bytes} bytes)", style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text(item.attribution?.let { DownloadEvidence.core(it.prompt).take(40) } ?: "Unlinked / not a generated image") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Unlinked / not a generated image") }, onClick = { menu = false; controller.attribute(item.id, null) })
                        val candidates = state.dispatches + listOfNotNull(item.attribution?.takeIf { a -> state.dispatches.none { it.id == a.id } })
                        for (d in candidates) DropdownMenuItem(text = { Text("${Providers.get(d.provider)?.name ?: d.provider}: ${DownloadEvidence.core(d.prompt)}", maxLines = 2) }, onClick = { menu = false; controller.attribute(item.id, d.id) })
                    }
                }
                TextButton(onClick = { controller.removeDownload(item.id) }) { Text("Remove record") }
            }
        }
    }
}

@Composable
private fun FavoritesSection(prompt: PromptState, controller: PromptController, onShare: (String, String) -> String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Favorites", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { onShare(PromptController.EXPORT_NAME, controller.exportText())?.let(controller::report) }, enabled = prompt.kept.isNotEmpty()) { Text("Export") }
    }
    if (prompt.kept.isEmpty()) Text("No favorites yet.", style = MaterialTheme.typography.bodySmall)
    for (core in prompt.kept) {
        Column(Modifier.fillMaxWidth()) {
            Text(core, style = MaterialTheme.typography.bodyMedium)
            Row { TextButton(onClick = { controller.setPremise(core) }) { Text("Use") }; TextButton(onClick = { controller.removeFavorite(core) }) { Text("Remove") } }
        }
    }
}

/**
 * The artistic-quality study (app/evaluation.mjs): a blinded, balanced comparison of grammar, plain model, graph-guided
 * model and graph-guided model with frozen preferences. It generates prompts only; images are made and rated outside
 * the app, and nothing is submitted automatically. Needs an unlocked provider session, as the web study does.
 */
@Composable
private fun StudySection(controller: PromptController, study: StudyController, scope: kotlinx.coroutines.CoroutineScope, onShare: (String, String) -> String?) {
    val ui by study.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf("5") }
    var studySeed by remember { mutableStateOf("481") }
    var images by remember { mutableStateOf("17,47,89,131") }
    var provider by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Artistic quality study", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { open = !open }, modifier = Modifier.testTag("study-toggle")) { Text(if (open) "Close" else "Open") }
    }
    if (!open) return
    Column(Modifier.testTag("study"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Compare grammar, plain model, graph-guided model and graph-guided model with frozen preferences. The blind packet holds prompts and image seeds, not their source. No images are submitted automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(value = count, onValueChange = { count = it }, label = { Text("Prompts per generator (1–20)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = studySeed, onValueChange = { studySeed = it }, label = { Text("Study randomization seed") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = images, onValueChange = { images = it }, label = { Text("Shared image seeds (comma-separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = provider, onValueChange = { provider = it }, label = { Text("Image generator") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = version, onValueChange = { version = it }, label = { Text("Exact image model version/checkpoint") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = settings, onValueChange = { settings = it }, label = { Text("Fixed settings (JSON object, no seeds or prompts)") }, placeholder = { Text("{\"aspect_ratio\":\"1:1\",\"style\":\"raw\"}") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { scope.launch { study.start(count, studySeed, images, provider, version, settings) } }, enabled = !ui.running, modifier = Modifier.testTag("study-start")) { Text(if (ui.running) "Running…" else "Generate blinded study") }
            OutlinedButton(onClick = { study.blindText()?.let { onShare("blind.json", it)?.let(controller::report) } }, enabled = ui.blind != null && !ui.running) { Text("Export blind packet") }
            OutlinedButton(onClick = { study.keyText()?.let { onShare("key.json", it)?.let(controller::report) } }, enabled = ui.key != null && !ui.running) { Text("Export private key") }
        }
        if (ui.message.isNotEmpty()) Text(ui.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("study-message"))
        Text("Do not share the private key with reviewers, and do not open it until the human and optional model ratings are recorded. Export both files before leaving. Failures stay in the key; no fallback counts as a successful local prompt.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ui.blind?.let { blind ->
            for (item in (blind.getValue("prompts") as kotlinx.serialization.json.JsonArray)) {
                val o = item as kotlinx.serialization.json.JsonObject
                Text("${(o.getValue("id") as kotlinx.serialization.json.JsonPrimitive).content}: ${(o.getValue("prompt") as kotlinx.serialization.json.JsonPrimitive).content}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
