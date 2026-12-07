package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.key
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * The live provider page fills the window; a compact draggable card floats over it and hides to an orb. Compose and
 * the WebView are siblings in one window, so touches outside the card reach the site. A sign-in pop-up the page opens
 * (window.open) sits above the page until it closes. Nothing here sends anything by itself: every send is a button
 * the user presses, through [PromptController.send].
 */
@Composable
fun PromptScreen(controller: PromptController, model: LocalModelHost, study: StudyController, providerView: WebView, popup: WebView?, onClosePopup: () -> Unit, onShare: (String, String) -> String?) {
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val scope = rememberCoroutineScope()
    val overlay = remember { OverlayController() }
    Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        key(providerView) { AndroidView(factory = { providerView }, modifier = Modifier.fillMaxSize().testTag("provider-web")) }
        FloatingOverlay(
            overlay, Modifier.fillMaxSize(),
            header = { OverlayHeader(prompt, ws, controller, overlay) },
            body = {
                Text(controller.statusLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, modifier = Modifier.padding(vertical = 4.dp).semantics { contentDescription = "Status" }.testTag("status"))
                if (ws.blank) Button(onClick = { runCatching { controller.workspace.open(prompt.provider) } }, modifier = Modifier.testTag("retry")) { Text("Retry") }
                else if (ws.provider == null) Button(onClick = { runCatching { controller.workspace.open(prompt.provider) }.onFailure { controller.workspace.closeBrowser() } }) { Text("Open provider") }
                else if (!ws.authorized) Button(onClick = { scope.launch { controller.workspace.confirm() } }, enabled = ws.confirmEnabled, modifier = Modifier.testTag("confirm")) { Text("I have signed in") }
                if (!ws.blank) PromptPanel(prompt, ws, controller, model, study, scope, onShare, overlay.state == OverlayState.EXPANDED)
            },
        )
        if (popup != null) SignInWindow(popup, onClosePopup)
    }
}

@Composable
private fun RowScope.OverlayHeader(prompt: PromptState, ws: WorkspaceState, controller: PromptController, overlay: OverlayController) {
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 6.dp)) {
        TextButton(onClick = { menu = true }, modifier = Modifier.testTag("provider")) { Text("∞ " + (Providers.get(prompt.provider)?.name ?: prompt.provider)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for (p in Providers.all.values) DropdownMenuItem(text = { Text(p.name) }, onClick = { menu = false; controller.setProvider(p.id) })
            if (ws.provider != null) DropdownMenuItem(text = { Text("Close browser") }, enabled = ws.closeEnabled, onClick = { menu = false; controller.workspace.closeBrowser() })
        }
    }
    Spacer(Modifier.weight(1f))
    TextButton(onClick = overlay::toggleExpanded, modifier = Modifier.testTag("expand")) { Text(if (overlay.state == OverlayState.EXPANDED) "Less" else "More") }
    TextButton(onClick = overlay::hide, modifier = Modifier.testTag("toggle-panel")) { Text("Hide") }
}

/** The pop-up window of a provider page (OAuth sign-in), full over the page; closes by its button or the page's own window.close(). */
@Composable
private fun SignInWindow(popup: WebView, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize().padding(8.dp).testTag("popup-window"), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Sign in", style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = onClose, modifier = Modifier.testTag("popup-close")) { Text("Close") }
            }
            key(popup) { AndroidView(factory = { popup }, modifier = Modifier.weight(1f).fillMaxWidth()) }
        }
    }
}

@Composable
private fun PromptPanel(prompt: PromptState, ws: WorkspaceState, controller: PromptController, model: LocalModelHost, study: StudyController, scope: kotlinx.coroutines.CoroutineScope, onShare: (String, String) -> String?, expanded: Boolean) {
    var familyMenu by remember { mutableStateOf(false) }
    val locked = !ws.authorized
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("prompt-panel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = prompt.premise, onValueChange = controller::setPremise, label = { Text("Premise") }, minLines = 1, maxLines = 3, modifier = Modifier.fillMaxWidth().testTag("premise"))
        Button(onClick = { scope.launch { controller.send(generateNew = true) } }, enabled = !prompt.sending && !locked) { Text("Generate & send") }
        if (expanded) {
            Text("A GENERATOR OF UNRESOLVED PREMISES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { scope.launch { controller.send(generateNew = false) } }, enabled = !prompt.sending && !locked) { Text("Send current prompt") }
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
            Text(Grammar.SUFFIX, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
