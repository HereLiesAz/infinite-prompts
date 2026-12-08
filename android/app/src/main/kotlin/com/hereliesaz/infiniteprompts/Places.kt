package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import compose.conveyance.foundation.ConveyChip
import compose.conveyance.foundation.ConveyField
import compose.conveyance.foundation.ConveyListItem
import compose.conveyance.foundation.ConveyMenu
import compose.conveyance.foundation.ConveyMenuItem
import compose.conveyance.foundation.ConveySegmentedControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val Gap = Arrangement.spacedBy(10.dp)

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Chip(label: String, selected: Boolean = false, onClick: () -> Unit) = ConveyChip(label = { Text(label) }, selected = selected, onClick = onClick)

/** The current premise, its favorite and its reversible vote. Votes are independent of favorites (AGENTS.md). */
@Composable
fun PromptPlace(prompt: PromptState, controller: PromptController) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Gap) {
        ConveyField(value = prompt.premise, onValueChange = controller::setPremise, label = "Premise", modifier = Modifier.fillMaxWidth())
        Hint(Grammar.SUFFIX)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(if (prompt.favorited) "Favorited" else "Favorite", prompt.favorited, controller::toggleFavorite)
            Chip("Like", prompt.vote == 1) { controller.vote(1) }
            Chip("Dislike", prompt.vote == -1) { controller.vote(-1) }
        }
    }
}

/** Where prompts come from: the grammar or an on-device model, and which mechanism family the grammar draws on. */
@Composable
fun SourcePlace(prompt: PromptState, controller: PromptController, model: LocalModelHost) {
    val installed by model.installed.collectAsState()
    val busy by model.busy.collectAsState()
    val status by model.status.collectAsState()
    val loaded by model.loaded.collectAsState()
    val modes = listOf("pattern" to "Grammar", "lfm" to "Graph + model", "hybrid" to "Hybrid", "adaptive" to "Adaptive")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Gap) {
        ConveySegmentedControl(options = modes.map { it.first }, selected = prompt.mode, onSelect = controller::setMode) { mode, _ ->
            Text(modes.first { it.first == mode }.second)
        }
        if (prompt.mode != "pattern") {
            Hint(status)
            if (!installed) Chip(if (busy) "Installing…" else "Install model") { if (!busy) model.install() }
            else if (!loaded) Chip(if (busy) "Loading…" else "Load model") { if (!busy) model.retryLoad() }
        }
        if (prompt.mode != "lfm") {
            Hint("Mechanism")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in listOf("any") + Grammar.families) Chip(f.replaceFirstChar { it.uppercase() }, prompt.family == f) { controller.setFamily(f) }
            }
        }
    }
}

@Composable
fun FavoritesPlace(prompt: PromptState, controller: PromptController, onShare: (String, String) -> String?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Gap) {
        if (prompt.kept.isEmpty()) Hint("No favorites yet.")
        else Chip("Export") { onShare(PromptController.EXPORT_NAME, controller.exportText())?.let(controller::report) }
        for (core in prompt.kept) ConveyListItem(
            title = { Text(core) },
            onClick = { controller.setPremise(core) },
            trailing = { Chip("Remove") { controller.removeFavorite(core) } },
        )
    }
}

/** Only an explicit attribution to an actual originating prompt counts; unlinked files and repeats do not (AGENTS.md). */
@Composable
fun DownloadsPlace(prompt: PromptState, controller: PromptController) {
    val state = prompt.evidence
    val pending = state.downloads.count { it.attribution == null }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Gap) {
        Hint("${state.downloads.size} completed image-download candidates, $pending unlinked. Choose the prompt each generated image came from; unlinked files and repeated saves do not count toward preferences.")
        for (item in state.downloads) {
            var open by remember(item.id) { mutableStateOf(false) }
            val unlinked = "Unlinked / not a generated image"
            val candidates = state.dispatches + listOfNotNull(item.attribution?.takeIf { a -> state.dispatches.none { it.id == a.id } })
            val entries = listOf(ConveyMenuItem(label = unlinked, key = "")) +
                candidates.map { ConveyMenuItem(label = "${Providers.get(it.provider)?.name ?: it.provider}: ${DownloadEvidence.core(it.prompt)}".take(80), key = it.id) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${item.filename} (${item.bytes} bytes)", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConveyMenu(
                        label = item.attribution?.let { DownloadEvidence.core(it.prompt).take(40) } ?: unlinked,
                        items = entries, expanded = open, onExpandedChange = { open = it },
                        onItemClick = { picked -> open = false; controller.attribute(item.id, (picked.key as String).ifEmpty { null }) },
                    )
                    Chip("Remove record") { controller.removeDownload(item.id) }
                }
            }
        }
    }
}

/**
 * The artistic-quality study (app/evaluation.mjs): a blinded, balanced comparison of grammar, plain model, graph-guided
 * model and graph-guided model with frozen preferences. It generates prompts only; images are made and rated outside the
 * app, and nothing is submitted automatically. Needs an unlocked provider session, as the web study does.
 */
@Composable
fun StudyPlace(controller: PromptController, study: StudyController, scope: CoroutineScope, onShare: (String, String) -> String?) {
    val ui by study.state.collectAsState()
    var count by remember { mutableStateOf("5") }
    var seed by remember { mutableStateOf("481") }
    var images by remember { mutableStateOf("17,47,89,131") }
    var provider by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Gap) {
        Hint("Compares grammar, plain model, graph-guided model and graph-guided model with frozen preferences. The blind packet holds prompts and image seeds, not their source. No images are submitted automatically.")
        ConveyField(count, { count = it }, "Prompts per generator (1–20)", Modifier.fillMaxWidth())
        ConveyField(seed, { seed = it }, "Study randomization seed", Modifier.fillMaxWidth())
        ConveyField(images, { images = it }, "Shared image seeds (comma-separated)", Modifier.fillMaxWidth())
        ConveyField(provider, { provider = it }, "Image generator", Modifier.fillMaxWidth())
        ConveyField(version, { version = it }, "Exact image model version or checkpoint", Modifier.fillMaxWidth())
        ConveyField(settings, { settings = it }, "Fixed settings (JSON object, no seeds or prompts)", Modifier.fillMaxWidth())
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(if (ui.running) "Running…" else "Generate blinded study") { if (!ui.running) scope.launch { study.start(count, seed, images, provider, version, settings) } }
            Chip("Export blind packet") { if (ui.blind != null && !ui.running) study.blindText()?.let { onShare("blind.json", it)?.let(controller::report) } }
            Chip("Export private key") { if (ui.key != null && !ui.running) study.keyText()?.let { onShare("key.json", it)?.let(controller::report) } }
        }
        if (ui.message.isNotEmpty()) Text(ui.message, style = MaterialTheme.typography.bodySmall)
        Hint("Do not share the private key with reviewers, and do not open it until the ratings are recorded. Export both files before leaving. Failures stay in the key; no fallback counts as a successful local prompt.")
        ui.blind?.let { blind ->
            for (item in blind.getValue("prompts") as JsonArray) {
                val o = item as JsonObject
                Text("${(o.getValue("id") as JsonPrimitive).content}: ${(o.getValue("prompt") as JsonPrimitive).content}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Changing provider locks the overlay (Workspace); closing the browser does too. */
@Composable
fun ProviderPlace(prompt: PromptState, ws: WorkspaceState, controller: PromptController) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Gap) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in Providers.all.values) Chip(p.name, prompt.provider == p.id) { controller.setProvider(p.id) }
        }
        if (ws.closeEnabled) Chip("Close browser") { controller.workspace.closeBrowser() }
        Hint(controller.statusLine())
    }
}
