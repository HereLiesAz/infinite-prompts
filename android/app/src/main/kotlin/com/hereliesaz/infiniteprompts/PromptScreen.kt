package com.hereliesaz.infiniteprompts

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.widget.Toast
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import compose.conveyance.foundation.ConveyChip
import compose.conveyance.orb.OrbShell
import compose.conveyance.orb.OrbState
import kotlinx.coroutines.launch

/**
 * The live provider page fills the window and the orb floats over it (convey's `compose.conveyance.orb`, lifted from
 * IDEaz). The orb is the whole interface: a text input and a menu. It offers only what is pertinent now, and anything
 * that cannot be used at this moment is not offered. A touch on the page fades the orb. A sign-in pop-up the page
 * opens (window.open) sits above the page until it closes. Nothing here sends anything by itself: Generate, Send
 * current and the prompt pill are explicit presses that go through [PromptController.send], which refuses until
 * sign-in is confirmed and the composer probe has passed.
 */
@Composable
fun PromptScreen(controller: PromptController, model: LocalModelHost, study: StudyController, providerView: WebView, popup: WebView?, onClosePopup: () -> Unit, onShare: (String, String) -> String?) {
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val installed by model.installed.collectAsState()
    val loaded by model.loaded.collectAsState()
    val busy by model.busy.collectAsState()
    val studyUi by study.state.collectAsState()
    val scope = rememberCoroutineScope()
    val orb = remember { OrbState() }
    // History is not observable; read it when the panel opens or the page reports something.
    val canGoBack = remember(orb.expanded, ws.message, ws.provider, popup) { popup != null || providerView.canGoBack() }
    val evidence = prompt.evidence
    val entries = orbActions(
        OrbContext(
            providerOpen = ws.provider != null, blank = ws.blank, confirmEnabled = ws.confirmEnabled, authorized = ws.authorized,
            sending = prompt.sending, placesOpen = orb.placesOpen, canGoBack = canGoBack, provider = prompt.provider,
            hasPremise = prompt.core.isNotEmpty(), favorited = prompt.favorited, vote = prompt.vote, mode = prompt.mode, family = prompt.family,
            modelInstalled = installed, modelLoaded = loaded, modelBusy = busy,
            hasUnlinkedDownload = evidence.downloads.any { it.attribution == null }, hasDispatch = evidence.dispatches.isNotEmpty(), hasDownload = evidence.downloads.isNotEmpty(),
            studyRunning = studyUi.running, hasBlind = studyUi.blind != null, hasKey = studyUi.key != null,
        ),
    )
    // The orb has no text area, so the workspace's status and failures ("composer unavailable", "page is blank", a
    // download that could not start) surface as a system toast. Without this a failed confirm or send is silent.
    val context = LocalContext.current
    LaunchedEffect(ws.message) {
        if (ws.message.isNotBlank() && ws.message != WorkspaceState().message) Toast.makeText(context, ws.message, Toast.LENGTH_LONG).show()
    }
    // A change of context makes an open panel stale.
    LaunchedEffect(ws.provider, ws.blank, ws.authorized, prompt.sending) { orb.collapse() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        key(providerView) { ProviderPage(providerView, orb) }
        OrbShell(
            state = orb,
            sheetClearance = 0.dp,
            atFullHeight = false,
            actions = entries.map { it.toButton() },
            prompt = OrbEntry(OrbAction.Prompt).toButton(),
            promptHint = "Premise",
            face = { _ -> AppIcon() },
            onAction = { button ->
                val entry = OrbEntry.of(button)
                orb.collapse()
                when (entry.action) {
                    OrbAction.OpenProvider, OrbAction.Retry -> runCatching { controller.workspace.open(prompt.provider) }.onFailure { controller.workspace.closeBrowser() }
                    OrbAction.SignedIn -> scope.launch { controller.workspace.confirm() }
                    OrbAction.Generate -> scope.launch { controller.send(generateNew = true) }
                    OrbAction.SendCurrent -> scope.launch { controller.send(generateNew = false) }
                    OrbAction.Prompt -> orb.openPrompt()
                    OrbAction.Places -> orb.openPlaces()
                    // The page's own history, never a send. A sign-in pop-up closes first.
                    OrbAction.Back -> if (popup != null) onClosePopup() else if (providerView.canGoBack()) providerView.goBack()
                    OrbAction.Reload -> providerView.reload()
                    OrbAction.CloseBrowser -> controller.workspace.closeBrowser()
                    OrbAction.Sending -> Unit
                    OrbAction.Keep -> controller.toggleFavorite()
                    OrbAction.Like -> controller.vote(1)
                    OrbAction.Dislike -> controller.vote(-1)
                    OrbAction.SwitchProvider -> entry.arg?.let(controller::setProvider)
                    OrbAction.ChangeSource -> controller.setMode(nextSource(prompt.mode, loaded))
                    OrbAction.ChangeMechanism -> controller.setFamily(nextMechanism(prompt.family))
                    OrbAction.InstallModel -> model.install()
                    OrbAction.LoadModel -> model.retryLoad()
                    // Explicit and the user's: the newest download to the newest dispatched prompt (both lists are newest first).
                    OrbAction.LinkDownload -> {
                        val d = evidence.downloads.firstOrNull { it.attribution == null }
                        val p = evidence.dispatches.firstOrNull()
                        if (d != null && p != null) controller.attribute(d.id, p.id)
                    }
                    OrbAction.RemoveDownload -> evidence.downloads.firstOrNull()?.let { controller.removeDownload(it.id) }
                    OrbAction.RunStudy -> scope.launch { study.start("5", "481", "17,47,89,131", Providers.get(prompt.provider)?.name ?: prompt.provider, "unspecified", "{}") }
                    OrbAction.ExportBlind -> study.blindText()?.let { onShare("blind.json", it)?.let(controller::report) }
                    OrbAction.ExportKey -> study.keyText()?.let { onShare("key.json", it)?.let(controller::report) }
                }
            },
            onSubmitPrompt = { text ->
                orb.collapse()
                controller.setPremise(text)
                scope.launch { controller.send(generateNew = false) }
            },
        )
        if (popup != null) SignInWindow(popup, onClosePopup)
    }
}

/** The app's own launcher icon, drawn in the orb. */
@Composable
private fun AppIcon() {
    val context = LocalContext.current
    // A missing icon (Robolectric has none registered) draws nothing instead of crashing the face.
    val bitmap = remember(context) { runCatching { context.packageManager.getApplicationIcon(context.packageName).toBitmap().asImageBitmap() }.getOrNull() }
    if (bitmap == null) return
    Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape))
}

/** The page under the orb. Any touch on it fades the orb (a double tap on the orb brings it back); the touch is never consumed. */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun ProviderPage(view: WebView, orb: OrbState) {
    AndroidView(
        factory = { view },
        update = { it.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) orb.appTouched(); false } },
        modifier = Modifier.fillMaxSize().testTag("provider-web"),
    )
}

/** The pop-up window of a provider page (OAuth sign-in), full over the page; closes by its chip or the page's own window.close(). */
@Composable
private fun SignInWindow(popup: WebView, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize().padding(8.dp).testTag("popup-window"), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ConveyChip(label = { Text("Close sign-in") }, onClick = onClose)
            }
            key(popup) { AndroidView(factory = { popup }, modifier = Modifier.weight(1f).fillMaxWidth()) }
        }
    }
}
