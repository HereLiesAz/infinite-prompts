package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp

/**
 * The body of the orb's dialog: one text area holding the premise. It opens on a freshly generated one; tapping it swaps the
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
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = premise,
            onValueChange = onPremise,
            modifier = Modifier.fillMaxWidth().weight(1f).onFocusChanged { onFocus(it.isFocused) },
            placeholder = { Text("Premise") },
        )
        val note = when {
            status.isNotBlank() -> status
            !authorized -> "Sign in on the page and confirm in the orb before anything can be sent."
            else -> ""
        }
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
