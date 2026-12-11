package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import compose.conveyance.foundation.ConveyChip

/**
 * The body of the orb's dialog: a text area holding the premise and one for the style suffix. It opens on a freshly generated one; tapping it swaps the
 * orb's buttons for prompt generation (see [generationActions]). Nothing here sends: that is the orb's Send, an explicit press.
 *
 * @param onFocus whether the text area has focus.
 */
@Composable
fun PromptDialogContent(
    controller: PromptController,
    onFocus: (Boolean) -> Unit,
) {
    // Collected here, not passed in: the dialog's content outlives the composition that built it, so values captured
    // there would go stale.
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val premise = prompt.premise
    val status = prompt.status
    val authorized = ws.authorized
    val onPremise = controller::setPremise
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = premise,
            onValueChange = onPremise,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 200.dp).onFocusChanged { onFocus(it.isFocused) },
            placeholder = { Text("Premise") },
        )
        var removing by remember { mutableStateOf(false) }
        var newChunk by remember { mutableStateOf("") }
        // Saved chunks of the suffix: tap one to put it in the suffix or take it out. In remove mode a tap deletes it.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            prompt.chunks.forEach { chunk ->
                ConveyChip(
                    label = { Text(if (removing) "Remove: $chunk" else chunk) },
                    selected = !removing && SuffixChunks.included(prompt.suffix, chunk),
                    onClick = { if (removing) controller.deleteChunk(chunk) else controller.toggleChunk(chunk) },
                )
            }
            ConveyChip(label = { Text(if (removing) "Done removing" else "Remove chunks") }, selected = removing, onClick = { removing = !removing })
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The suffix added to every premise. Blank means the standard one.
            OutlinedTextField(
                value = prompt.suffix,
                onValueChange = controller::setSuffix,
                modifier = Modifier.fillMaxWidth().onFocusChanged { onFocus(it.isFocused) },
                label = { Text("Suffix, added to every premise") },
                maxLines = 3,
            )
            OutlinedTextField(
                value = newChunk,
                onValueChange = { newChunk = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Save a chunk for the chips") },
                maxLines = 2,
            )
            if (newChunk.isNotBlank()) ConveyChip(label = { Text("Save chunk") }, onClick = { controller.saveChunk(newChunk); newChunk = "" })
            val note = when {
                status.isNotBlank() -> status
                !authorized -> "Sign in on the page and confirm in the orb before anything can be sent."
                else -> ""
            }
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
