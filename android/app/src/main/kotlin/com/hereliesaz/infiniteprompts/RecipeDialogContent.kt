package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** How prompts are built: say what should change and approve the model's proposal, or edit the recipe by hand. */
@Composable
fun RecipeDialogContent(controller: PromptController, onDone: () -> Unit, rewriter: RecipeRewriter = remember { RecipeRewriter(HttpChatTransport) }) {
    val prompt by controller.state.collectAsState()
    var direction by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val editing = source
        if (editing != null) {
            OutlinedTextField(editing, { source = it }, Modifier.fillMaxWidth().heightIn(max = 360.dp), label = { Text("Recipe (JSON)") })
            Row {
                TextButton(onClick = { if (controller.editRecipe(editing)) source = null }) { Text("Save") }
                TextButton(onClick = { controller.resetRecipe(); source = null }) { Text("Reset") }
                TextButton(onClick = { source = null }) { Text("Cancel") }
            }
        } else {
            OutlinedTextField(direction, { direction = it }, Modifier.fillMaxWidth(), label = { Text("What should change?") }, maxLines = 5)
            if (prompt.mode == "pattern") Text("Pattern mode: only grammar and banned words change.", style = MaterialTheme.typography.bodySmall)
            Text("Sent with the recipe to a free model that may log it.", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(enabled = direction.isNotBlank() && !prompt.rewriting, onClick = { controller.requestRecipe(direction, rewriter) }) { Text("Propose") }
                TextButton(onClick = { source = prompt.recipe.toJson() }) { Text("Edit") }
                TextButton(onClick = onDone) { Text("Back") }
            }
        }
        prompt.proposal?.takeIf { editing == null }?.let { proposal ->
            Text("${proposal.model} proposes:\n${prompt.recipe.changes(proposal.recipe)}", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = controller::acceptProposal) { Text("Accept") }
                TextButton(onClick = controller::discardProposal) { Text("Discard") }
            }
        }
        if (prompt.recipeNote.isNotEmpty()) Text(prompt.recipeNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
