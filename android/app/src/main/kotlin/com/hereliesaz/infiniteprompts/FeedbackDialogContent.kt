package com.hereliesaz.infiniteprompts

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import compose.conveyance.foundation.ConveyChip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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

@Composable
private fun PhotoFeedbackContent(controller: PromptController, state: PromptState) {
    val context = LocalContext.current
    val thumbnails = remember(context) { PhotoThumbnails(context) }
    val scope = rememberCoroutineScope()
    var digest by remember { mutableStateOf(state.evidence.photos.firstOrNull()?.digest) }
    var dispatchId by remember { mutableStateOf(state.evidence.photos.firstOrNull()?.attribution?.id) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    // Keep the inverse edit's preview as well as active feedback. Prune when entering review,
    // never in response to an in-flight picker or while editing a newly selected image.
    LaunchedEffect(thumbnails) { thumbnails.prune(controller.retainedPhotoDigests()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            busy = true
            failure = null
            scope.launch {
                try {
                    val imported = thumbnails.importPhoto(uri)
                    digest = imported
                    dispatchId = controller.state.value.evidence.photos.firstOrNull { it.digest == imported }?.attribution?.id
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = e.message ?: "Unable to read selected photo."
                } finally { busy = false }
            }
        }
    }
    TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        enabled = !busy && state.evidence.dispatches.isNotEmpty()) { Text(if (busy) "Reading image…" else "Choose photo") }
    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (state.evidence.photos.isNotEmpty()) {
        Text("Previously rated photos", style = MaterialTheme.typography.labelMedium)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
            items(state.evidence.photos, key = { it.digest }) { row ->
                TextButton(onClick = { digest = row.digest; dispatchId = row.attribution.id },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhotoPreview(thumbnails, row.digest, Modifier.weight(0.4f), 64)
                        Text((if (row.vote == 1) "Liked: " else "Disliked: ") +
                            DownloadEvidence.core(row.attribution.prompt, row.attribution.suffix),
                            modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    val selected = digest
    if (selected == null) {
        Text(if (state.evidence.dispatches.isEmpty()) "Send a prompt first, then select its resulting photo."
            else "Choose a saved result and identify the prompt that produced it. Nothing is inferred from the latest send.")
        return
    }
    val saved = state.evidence.photos.firstOrNull { it.digest == selected }
    val dispatches = (listOfNotNull(saved?.attribution) + state.evidence.dispatches).distinctBy { it.id }
    PhotoPreview(thumbnails, selected, Modifier.fillMaxWidth(), 180)
    Text("Which prompt produced this image?", style = MaterialTheme.typography.labelMedium)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 160.dp)) {
        items(dispatches, key = { it.id }) { row ->
            TextButton(onClick = { dispatchId = row.id }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text((if (dispatchId == row.id) "✓ " else "") + (Providers.get(row.provider)?.name ?: row.provider) +
                    ": " + row.prompt, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val chosen = dispatches.firstOrNull { it.id == dispatchId }
    if (chosen != null && !busy) {
        Text(chosen.prompt, style = MaterialTheme.typography.bodySmall)
        FeedbackVotes(saved?.takeIf { it.attribution.id == chosen.id }?.vote, { vote ->
            if (saved?.attribution?.id == chosen.id && saved?.vote == vote) controller.clearPhoto(selected)
            else controller.ratePhoto(selected, chosen.id, vote)
        }, { controller.clearPhoto(selected) })
    } else if (saved != null) {
        TextButton(onClick = { controller.clearPhoto(selected) }) { Text("Clear photo rating") }
    }
    Text("Only the linked prompt's preference signal is learned; the photo itself is not passed to the model.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun PhotoPreview(thumbnails: PhotoThumbnails, digest: String, modifier: Modifier, maxHeight: Int) {
    val bitmap by produceState<Bitmap?>(null, thumbnails, digest) {
        value = null
        value = thumbnails.preview(digest)
    }
    val image = bitmap
    if (image != null) Image(image.asImageBitmap(), contentDescription = "Selected photo",
        modifier = modifier.heightIn(max = maxHeight.dp), contentScale = ContentScale.Fit)
    else Text("Preview unavailable", modifier = modifier, style = MaterialTheme.typography.bodySmall)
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
