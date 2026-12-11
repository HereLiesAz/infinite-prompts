package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = premise,
            onValueChange = onPremise,
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).onFocusChanged { onFocus(it.isFocused) },
            placeholder = { Text("Premise") },
        )
        // The style suffix added to every premise. Blank means the standard one.
        OutlinedTextField(
            value = prompt.suffix,
            onValueChange = controller::setSuffix,
            modifier = Modifier.fillMaxWidth().onFocusChanged { onFocus(it.isFocused) },
            label = { Text("Suffix, added to every premise") },
            maxLines = 3,
        )
        val note = when {
            status.isNotBlank() -> status
            !authorized -> "Sign in on the page and confirm in the orb before anything can be sent."
            else -> ""
        }
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
