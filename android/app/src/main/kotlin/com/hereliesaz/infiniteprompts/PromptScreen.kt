package com.hereliesaz.infiniteprompts

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import compose.conveyance.foundation.ConveyChip
import compose.conveyance.foundation.ConveySheet
import compose.conveyance.orb.OrbShell
import compose.conveyance.orb.OrbState
import kotlinx.coroutines.launch

/**
 * The live provider page fills the window and the orb floats over it (convey's `compose.conveyance.orb`, lifted from
 * IDEaz). The orb offers only what is pertinent now; everything else is a place, a sheet over the page. Compose and the
 * WebView are siblings in one window, so touches off the orb reach the site, and a touch there fades the orb.
 * A sign-in pop-up the page opens (window.open) sits above the page until it closes. Nothing here sends anything by
 * itself: Generate, Send current and the prompt pill are explicit presses that go through [PromptController.send],
 * which refuses until sign-in is confirmed and the composer probe has passed.
 */
@Composable
fun PromptScreen(controller: PromptController, model: LocalModelHost, study: StudyController, providerView: WebView, popup: WebView?, onClosePopup: () -> Unit, onShare: (String, String) -> String?) {
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val scope = rememberCoroutineScope()
    val orb = remember { OrbState() }
    var place by remember { mutableStateOf<Place?>(null) }
    val actions = orbActions(OrbContext(ws.provider != null, ws.blank, ws.confirmEnabled, ws.authorized, prompt.sending, orb.placesOpen))
    // A change of context makes an open panel stale; losing the unlock also closes any place that needs it.
    LaunchedEffect(ws.provider, ws.blank, ws.authorized, prompt.sending) { orb.collapse() }
    LaunchedEffect(ws.authorized) { if (!ws.authorized && place == Place.Study) place = null }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        key(providerView) { ProviderPage(providerView, orb) }
        OrbShell(
            state = orb,
            sheetClearance = 0.dp,
            atFullHeight = place != null,
            actions = actions.map { it.toButton() },
            prompt = OrbAction.Prompt.toButton(),
            promptHint = "Premise",
            onAction = { button ->
                when (OrbAction.of(button)) {
                    OrbAction.OpenProvider, OrbAction.Retry -> { orb.collapse(); runCatching { controller.workspace.open(prompt.provider) }.onFailure { controller.workspace.closeBrowser() } }
                    OrbAction.SignedIn -> { orb.collapse(); scope.launch { controller.workspace.confirm() } }
                    OrbAction.Generate -> { orb.collapse(); scope.launch { controller.send(generateNew = true) } }
                    OrbAction.SendCurrent -> { orb.collapse(); scope.launch { controller.send(generateNew = false) } }
                    OrbAction.Prompt -> orb.openPrompt()
                    OrbAction.Places -> orb.openPlaces()
                    // The page's own history, never a send. A sign-in pop-up closes first.
                    OrbAction.Back -> { orb.collapse(); if (popup != null) onClosePopup() else if (providerView.canGoBack()) providerView.goBack() }
                    OrbAction.Reload -> { orb.collapse(); providerView.reload() }
                    OrbAction.CloseBrowser -> { orb.collapse(); controller.workspace.closeBrowser() }
                    OrbAction.Sending -> Unit
                    OrbAction.PlacePrompt, OrbAction.PlaceSource, OrbAction.PlaceFavorites, OrbAction.PlaceDownloads, OrbAction.PlaceStudy, OrbAction.PlaceProvider ->
                        { place = OrbAction.of(button).place; orb.collapse() }
                }
            },
            onSubmitPrompt = { text ->
                orb.collapse()
                controller.setPremise(text)
                scope.launch { controller.send(generateNew = false) }
            },
        )
        ConveySheet(open = place != null, title = place?.title ?: "", onDismiss = { place = null }) {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()).testTag("place")) {
                when (place) {
                    Place.Prompt -> PromptPlace(prompt, controller)
                    Place.Source -> SourcePlace(prompt, controller, model)
                    Place.Favorites -> FavoritesPlace(prompt, controller, onShare)
                    Place.Downloads -> DownloadsPlace(prompt, controller)
                    Place.Study -> StudyPlace(controller, study, scope, onShare)
                    Place.Provider -> ProviderPlace(prompt, ws, controller)
                    null -> Unit
                }
            }
        }
        if (popup != null) SignInWindow(popup, onClosePopup)
    }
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
