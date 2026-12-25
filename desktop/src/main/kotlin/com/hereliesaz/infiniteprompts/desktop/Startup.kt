package com.hereliesaz.infiniteprompts.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hereliesaz.infiniteprompts.PromptController
import com.hereliesaz.infiniteprompts.WorkspaceTransport
import kotlinx.coroutines.CoroutineScope

/** Stands in until the browser exists. Nothing can be sent: the workspace is never opened before [target] is set. */
class LateTransport : WorkspaceTransport {
    var target: WorkspaceTransport? = null
    override fun open(provider: String) { target?.open(provider) }
    override fun close() { target?.close() }
    override fun lock() { target?.lock() }
    override fun check(requestId: String, provider: String) { target?.check(requestId, provider) }
    override fun send(requestId: String, provider: String, prompt: String) { target?.send(requestId, provider, prompt) }
    override fun setExpanded(expanded: Boolean) { target?.setExpanded(expanded) }
}

/** The first screen while there is no browser (downloading, failed, restart needed): what is happening, over the locked panel. */
@Composable
fun StartupScreen(controller: PromptController, message: String, progress: Float?, scope: CoroutineScope) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, color = MaterialTheme.colorScheme.onBackground)
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.padding(top = 16.dp).fillMaxWidth(0.5f), color = MaterialTheme.colorScheme.primary)
        }
        PromptPanel(controller, onExport = ::export, scope = scope, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}
