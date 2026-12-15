package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import compose.conveyance.foundation.ConveyChip

/**
 * Local review inside the existing orb dialog, not another generator or provider screen.
 * Prompt and photo feedback are separate. A selected photo requires an explicit originating
 * dispatch, and every edit is reversible. No action here can generate or send a premise.
 */
@Composable
internal fun FeedbackDialogContent(controller: PromptController) {
    val state by controller.state.collectAsState()
    var photos by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConveyChip(label = { Text("Prompts") }, selected = !photos, onClick = { photos = false })
            ConveyChip(label = { Text("Photos") }, selected = photos, onClick = { photos = true })
        }
        if (state.canUndoFeedback) TextButton(onClick = controller::undoFeedback) { Text("Undo last feedback change") }
        if (photos) PhotoFeedbackContent(controller, state) else PromptFeedbackContent(controller, state)
    }
}

@Composable
private fun PromptFeedbackContent(controller: PromptController, state: PromptState) {
    val cores = (listOf(state.core) + state.ratings.map { it.core } +
        state.evidence.dispatches.map { DownloadEvidence.core(it.prompt, it.suffix) }).filter { it.isNotBlank() }.distinct()
    var selected by remember { mutableStateOf(cores.firstOrNull().orEmpty()) }
    val core = selected
    val rating = state.ratings.firstOrNull { it.core == core }
    var reason by remember(core, rating?.vote, rating?.reason) { mutableStateOf(rating?.reason.orEmpty()) }
    if (cores.isEmpty() && core.isEmpty()) {
        Text("Generate or enter a premise to review it.")
        return
    }
    Text("Choose a prompt", style = MaterialTheme.typography.labelMedium)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 144.dp)) {
        items(cores, key = { it }) { item ->
            TextButton(onClick = { selected = item }, modifier = Modifier.fillMaxWidth()) {
                Text((if (core == item) "✓ " else "") + item, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (core.isEmpty()) return
    Text(core, style = MaterialTheme.typography.bodyMedium)
    FeedbackVotes(rating?.vote, { controller.voteOn(core, it) }, { controller.clearVote(core) })
    if (rating != null) {
        OutlinedTextField(
            value = reason,
            onValueChange = { reason = it.take(Feedback.MAX_REASON) },
            label = { Text(if (rating.vote == 1) "Why do you like this prompt?" else "Why don't you like this prompt?") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 5,
            supportingText = { Text("Optional; guides future on-device model generation.") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { controller.explainVote(core, reason) }, enabled = reason.trim() != rating.reason) { Text("Save reason") }
            if (rating.reason.isNotEmpty() || reason.isNotEmpty()) {
                TextButton(onClick = { reason = ""; controller.explainVote(core, "") }) { Text("Clear reason") }
            }
        }
    }
}

/** History remains editable even when the original page or image is no longer available. */
@Composable
private fun PhotoFeedbackContent(controller: PromptController, state: PromptState) {
    val rows = state.evidence.photos
    if (rows.isEmpty()) {
        Text("Drag the orb onto a generated image to review it.")
        return
    }
    var selected by remember { mutableStateOf(rows.first().digest) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
        items(rows, key = { it.digest }) { row ->
            TextButton(onClick = { selected = row.digest }, modifier = Modifier.fillMaxWidth()) {
                Text((if (selected == row.digest) "✓ " else "") + (if (row.vote == 1) "+ " else "− ") +
                    (row.reason.ifEmpty { row.attribution.prompt }) + " · " + row.digest.take(8),
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val row = rows.firstOrNull { it.digest == selected } ?: return
    Text(row.attribution.prompt, style = MaterialTheme.typography.bodySmall)
    var reason by remember(row.digest, row.reason) { mutableStateOf(row.reason) }
    FeedbackVotes(row.vote, { vote ->
        if (vote == row.vote) controller.clearPhoto(row.digest)
        else controller.ratePhoto(row.digest, row.attribution.id, vote, reason)
    }, { controller.clearPhoto(row.digest) })
    OutlinedTextField(reason, { reason = it.take(Feedback.MAX_REASON) }, label = { Text("Image review") }, modifier = Modifier.fillMaxWidth(), maxLines = 5)
    TextButton(onClick = { controller.ratePhoto(row.digest, row.attribution.id, row.vote, reason) }, enabled = reason.trim() != row.reason) { Text("Save review") }
}

/** Resolve the actual originating dispatch; do not automatically attach the newest prompt. */
@Composable
internal fun ImagePromptChoice(controller: PromptController, digest: String, provider: String?, selected: String?, onChoose: (String) -> Unit) {
    val state by controller.state.collectAsState()
    val known = state.evidence.photos.firstOrNull { it.digest == digest }?.attribution
    val dispatches = (listOfNotNull(known) + state.evidence.dispatches.filter { it.provider == provider }).distinctBy { it.id }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Which prompt produced this image?", style = MaterialTheme.typography.titleSmall)
        if (dispatches.isEmpty()) Text("No recorded prompt for this provider. Send a prompt first; an unrelated prompt will not be substituted.")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
            items(dispatches, key = { it.id }) { row ->
                TextButton(onClick = { onChoose(row.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text((if (selected == row.id) "✓ " else "") + row.prompt)
                }
            }
        }
    }
}

/** The selected sentiment stays visible; tapping it again or Clear retracts it. */
@Composable
private fun FeedbackVotes(vote: Int?, onVote: (Int) -> Unit, onClear: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        ConveyChip(label = { Text("Like") }, selected = vote == 1, onClick = { onVote(1) })
        ConveyChip(label = { Text("Dislike") }, selected = vote == -1, onClick = { onVote(-1) })
        if (vote != null) TextButton(onClick = onClear) { Text("Clear") }
    }
}
