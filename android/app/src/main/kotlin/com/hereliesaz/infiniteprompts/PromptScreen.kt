package com.hereliesaz.infiniteprompts

import android.net.Uri
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import android.annotation.SuppressLint
import android.content.Intent
import android.view.MotionEvent
import android.widget.Toast
import android.view.View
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hereliesaz.conveyance.Act
import com.hereliesaz.conveyance.ActEmphasis
import com.hereliesaz.conveyance.ActState
import com.hereliesaz.conveyance.ElementId
import com.hereliesaz.conveyance.Gate
import com.hereliesaz.conveyance.Outcome
import com.hereliesaz.conveyance.Place
import com.hereliesaz.conveyance.Refusal
import com.hereliesaz.conveyance.SubjectId
import compose.conveyance.foundation.ConveyChip
import compose.conveyance.foundation.LocalConveyEscortRegistry
import compose.conveyance.foundation.conveyGateLocation
import compose.conveyance.orb.OrbBounds
import compose.conveyance.orb.OrbDefaults
import compose.conveyance.orb.OrbDialog
import compose.conveyance.orb.OrbIcon
import compose.conveyance.orb.orbBackdrop
import compose.conveyance.orb.OrbShell
import compose.conveyance.orb.OrbState
import compose.conveyance.orb.rememberOrbState
import kotlinx.coroutines.coroutineScope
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
fun PromptScreen(controller: PromptController, model: LocalModelHost, study: StudyController, host: PageHost, onShare: (String, String) -> String?) {
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val installed by model.installed.collectAsState()
    val loaded by model.loaded.collectAsState()
    val busy by model.busy.collectAsState()
    val studyUi by study.state.collectAsState()
    val scope = rememberCoroutineScope()
    val rootView = LocalView.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val orb = rememberOrbState()
    val escortRegistry = LocalConveyEscortRegistry.current
    val providerView by host.views.collectAsState()
    val popup by host.popup.collectAsState()
    val downloadLearningFlow = remember(host) { (host as? DownloadAutomationHost)?.downloadLearning ?: MutableStateFlow(DownloadLearningStatus()) }
    val downloadLearning by downloadLearningFlow.collectAsState()
    // History is not observable; read it when the panel opens or the page reports something.
    val canGoBack = remember(orb.expanded, ws.message, ws.provider, popup) { popup != null || host.canGoBack() }
    val evidence = prompt.evidence
    val context = LocalContext.current
    val downloadFolderPreferences = remember(context) { PreferencesStore(context) }
    val downloadFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val previous = downloadFolderPreferences.get("android.downloadFolderUri")?.let { Uri.parse(it) }
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
                downloadFolderPreferences.put("android.downloadFolderUri", uri.toString())
                if (previous != null && previous != uri) {
                    val oldGrant = context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == previous }
                    if (oldGrant != null) {
                        val oldFlags = (if (oldGrant.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                            (if (oldGrant.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
                        if (oldFlags != 0) runCatching {
                            context.contentResolver.releasePersistableUriPermission(previous, oldFlags)
                        }
                    }
                }
            }.onSuccess {
                Toast.makeText(context, "Download folder selected.", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "The selected folder permission could not be saved: ${it.message ?: "permission denied"}", Toast.LENGTH_LONG).show()
            }
        }
    }
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bookmarks = remember { Bookmarks(PreferencesStore(context)) }
    var saved by remember { mutableStateOf(bookmarks.all()) }
    val iconCache = remember(context) { BookmarkIcons(context.applicationContext) }
    val siteIcons by iconCache.icons.collectAsState()
    val providerIcon = BookmarkIcons.origin(Providers.get(prompt.provider)?.url)?.let(siteIcons::get)
    val iconLoad by host.iconLoads.collectAsState()
    val knownPages = Providers.all.values.map { it.url } + saved
    // Cache misses are fetched once when Places first opens. A successful main-page load refreshes only its own origin.
    var openedPlaces by remember { mutableStateOf(false) }
    LaunchedEffect(orb.placesOpen) { if (orb.placesOpen) openedPlaces = true }
    // Closing Places does not interrupt a cache miss already in progress.
    LaunchedEffect(openedPlaces, saved) {
        if (openedPlaces) coroutineScope {
            knownPages.distinctBy { BookmarkIcons.origin(it) }.forEach { url ->
                launch { iconCache.load(url) }
            }
        }
    }
    LaunchedEffect(iconLoad, saved) {
        val loaded = iconLoad ?: return@LaunchedEffect
        if (knownPages.any { BookmarkIcons.origin(it) == BookmarkIcons.origin(loaded.url) }) {
            iconCache.load(loaded.url, refresh = true, browserIcon = loaded.icon, loadSequence = loaded.sequence)
        }
    }
    var addingChunk by remember { mutableStateOf(false) }
    var editingRecipe by remember { mutableStateOf(false) }
    var reviewingFeedback by remember { mutableStateOf(false) }
    var imageDigest by remember { mutableStateOf<String?>(null) }
    var imageDispatch by remember { mutableStateOf<String?>(null) }
    var imageVote by remember { mutableStateOf<Int?>(null) }
    var imageReview by remember { mutableStateOf("") }
    var dropSequence by remember { mutableStateOf(0L) }
    var choosingImagePrompt by remember { mutableStateOf(false) }
    // What the page has under the orb's center, asked as the orb moves. Read-only.
    var hover by remember { mutableStateOf(HoverKind.NONE) }
    // The orb's center follows the active task, then what it is over; convey morphs between these.
    val workflowIconKey = orbWorkflowIconKey(
        imageReviewActive = imageDigest != null,
        feedbackReviewActive = reviewingFeedback,
        dialogOpen = orb.dialogOpen,
        hover = hover,
        authorized = ws.authorized,
        confirmEnabled = ws.confirmEnabled,
    )
    // Vectors, not pictures: only a Vector icon is tinted with the orb's ink and morphs cleanly.
    val appMark = ImageVector.vectorResource(R.drawable.ic_orb)
    val workflowIcon = OrbIcon.Vector(
        when (workflowIconKey) {
            "image-review" -> Icons.Filled.ImageSearch
            "feedback-review" -> Icons.Filled.Feedback
            "premise-editor" -> Icons.Filled.AutoAwesome
            "text-target" -> Icons.Filled.EditNote
            "image-target" -> Icons.Filled.Photo
            else -> appMark
        }
    )
    fun closeImageReview() {
        dropSequence++
        imageDigest = null; imageDispatch = null; imageVote = null; imageReview = ""; choosingImagePrompt = false
        orb.collapse()
    }
    LaunchedEffect(orb.expanded) { if (!orb.expanded && imageDigest != null) closeImageReview() }
    LaunchedEffect(orb.dialogOpen) { if (!orb.dialogOpen) { addingChunk = false; reviewingFeedback = false; editingRecipe = false } }
    val ctx = OrbContext(
        providerOpen = ws.provider != null, blank = ws.blank, confirmEnabled = ws.confirmEnabled, authorized = ws.authorized,
        sending = prompt.sending, placesOpen = orb.placesOpen, canGoBack = canGoBack, provider = prompt.provider,
        hasPremise = prompt.core.isNotEmpty(), favorited = prompt.favorited, vote = prompt.vote, mode = prompt.mode, family = prompt.family,
        modelInstalled = installed, modelLoaded = loaded, modelBusy = busy,
        hasUnlinkedDownload = evidence.downloads.any { it.attribution == null }, hasDispatch = evidence.dispatches.isNotEmpty(), hasDownload = evidence.downloads.isNotEmpty(),
        studyRunning = studyUi.running, hasBlind = studyUi.blind != null, hasKey = studyUi.key != null,
        bookmarks = saved, dialogOpen = orb.dialogOpen, addingChunk = addingChunk, editingRecipe = editingRecipe,
        reviewingFeedback = reviewingFeedback, hasFeedback = prompt.ratings.isNotEmpty() || evidence.photos.isNotEmpty() || prompt.canUndoFeedback,
        reviewingImage = imageDigest != null, imageVote = imageVote,
        learningDownloader = downloadLearning.phase == DownloadLearningStatus.Phase.CAPTURING_FIRST || downloadLearning.phase == DownloadLearningStatus.Phase.CAPTURING_SECOND,
        supportsDownloadAutomation = host is DownloadAutomationHost,
        downloadPhase = downloadLearning.phase,
        hasCalibrationTarget = downloadLearning.calibrationTarget != null,
        selectedBatchImages = downloadLearning.selectedImages.size,
        failedBatchItem = downloadLearning.failedIndex != null,
        desktopMode = host.isDesktopMode(),
    )
    val entries = orbActions(ctx)
    // Without a text area on the screen, the workspace's status and failures ("composer unavailable", "page is blank", a
    // download that could not start) surface as a system toast. Without this a failed confirm or send is silent.
    LaunchedEffect(downloadLearning.phase, downloadLearning.completedSamples, downloadLearning.message) {
        if (downloadLearning.message.isNotBlank()) Toast.makeText(context, downloadLearning.message, Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(ws.message) {
        if (ws.message.isNotBlank() && ws.message != WorkspaceState().message) Toast.makeText(context, ws.message, Toast.LENGTH_LONG).show()
    }
    // The model, the study and the controller report here too; with the dialog closed there is no other place to show it.
    val modelStatus by model.status.collectAsState()
    val restingModelStatus = remember { model.status.value }
    // Download progress arrives per block: announce it in steps of ten percent.
    val modelNotice = Regex("^Local model: (\\d+)%").find(modelStatus)?.let { "Local model: ${it.groupValues[1].toInt() / 10 * 10}%" } ?: modelStatus
    LaunchedEffect(modelNotice) { if (modelNotice != restingModelStatus) Toast.makeText(context, modelNotice, Toast.LENGTH_SHORT).show() }
    LaunchedEffect(studyUi.message) { if (studyUi.message.isNotBlank()) Toast.makeText(context, studyUi.message, Toast.LENGTH_LONG).show() }
    LaunchedEffect(prompt.status) {
        if (!orb.dialogOpen && prompt.status.isNotBlank() && prompt.status != ws.message) Toast.makeText(context, prompt.status, Toast.LENGTH_LONG).show()
    }
    // A change of context makes an open panel stale.
    LaunchedEffect(ws.provider, ws.blank, ws.authorized, prompt.sending) { closeImageReview() }
    LaunchedEffect(providerView, iconLoad, popup) { if (imageDigest != null) closeImageReview() else dropSequence++ }

    /** Physical center of the same orb face used for composer confirmation and image hit testing. */
    fun orbTarget(): ComposerTarget? {
        val width = providerView.width
        val height = providerView.height
        if (width <= 0 || height <= 0) return null
        val bounds = with(density) {
            OrbBounds(width.toFloat(), height.toFloat(), OrbDefaults.Size.roundToPx().toFloat(), OrbDefaults.Margin.roundToPx().toFloat(), 0f)
        }
        val position = orb.position(bounds)
        val centerX = position.x.roundToInt() + bounds.orbPx / 2
        val centerY = position.y.roundToInt() + bounds.orbPx / 2
        val x = (if (rtl) width - centerX else centerX).toDouble() / width
        val y = centerY.toDouble() / height
        return if (x >= 0.0 && x < 1.0 && y >= 0.0 && y < 1.0) ComposerTarget(x, y) else null
    }

    // Ask only while a drop could mean something: a loaded page, the closed orb, nothing in flight or on top of it.
    val hoverActive = ws.provider != null && !ws.blank && !prompt.sending && popup == null && !orb.expanded
    LaunchedEffect(hoverActive, providerView, ws.authorized, iconLoad) {
        hover = HoverKind.NONE
        if (!hoverActive) return@LaunchedEffect
        var asked = 0
        // Asked on a steady beat, not only on movement: the page scrolls and re-renders under a resting orb.
        while (true) {
            val mine = ++asked
            val target = orbTarget()
            if (target == null) hover = HoverKind.NONE
            else host.hover(target) { kind -> if (mine == asked) hover = kind }
            delay(HOVER_INTERVAL_MS)
        }
    }

    fun openImageText() {
        choosingImagePrompt = false
        orb.collapse()
        orb.openPrompt()
    }

    /** Persist only explicitly linked, signed feedback. The text never enters the composer. */
    fun saveImageReview() {
        val digest = imageDigest ?: return
        val vote = imageVote
        if (vote == null) {
            Toast.makeText(context, "Choose + or − to rate this image.", Toast.LENGTH_SHORT).show()
            return
        }
        val dispatch = imageDispatch
        if (dispatch == null) {
            choosingImagePrompt = true
            orb.openDialog()
            return
        }
        controller.ratePhoto(digest, dispatch, vote, imageReview)
        val stored = controller.state.value.evidence.photos.firstOrNull { it.digest == digest }
        Toast.makeText(context, if (stored != null && stored.attribution.id == dispatch && stored.vote == vote && stored.reason == imageReview.trim())
            "Image review saved." else "Review not saved. Select the originating prompt again.", Toast.LENGTH_SHORT).show()
    }

    /** Every action, wherever it was pressed (the orb or its dialog). */
    suspend fun settleViewport() {
        fun keyboardUp() = ViewCompat.getRootWindowInsets(rootView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!keyboardUp()) return
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        var waits = 0
        while (keyboardUp() && waits++ < 20) delay(50)
        delay(200) // the page reflows to the full viewport
    }

    suspend fun openProviderThroughAct() {
        val act = Act.enter(
            id = "provider.open",
            place = Place.from("provider:${prompt.provider}", origin = ElementId("orb")),
            emphasis = ActEmphasis.Heroic,
            crossesNetwork = true,
            perform = {
                controller.workspace.open(prompt.provider)
                Outcome.Done
            },
        )
        if (act.engage() is ActState.Refused) controller.workspace.closeBrowser()
    }

    suspend fun confirmThroughAct() {
        val composer = ElementId("provider.composer")
        val providerPage = ElementId("provider.page")
        val act = Act.alter(
            id = "provider.confirm-sign-in",
            subject = SubjectId("provider.session"),
            property = "authorized",
            target = composer,
            requires = listOf(
                Gate("composer.target", livesAt = providerPage) {
                    controller.workspace.state.value.confirmEnabled && orbTarget() != null
                },
            ),
            emphasis = ActEmphasis.Heroic,
            crossesNetwork = true,
            perform = {
                val target = orbTarget()
                if (target == null) Outcome.Failed(Refusal.Invalid)
                else {
                    host.selectComposerTarget(target)
                    controller.workspace.confirm()
                    Outcome.Done
                }
            },
        )
        when (val state = act.engage()) {
            is ActState.Blocked -> escortRegistry.escortTo(state.gate.livesAt.value)
            else -> Unit
        }
    }

    suspend fun sendThroughAct(generateNew: Boolean) {
        val composer = ElementId("provider.composer")
        val providerPage = ElementId("provider.page")
        val act = Act.send(
            id = if (generateNew) "prompt.generate-and-send" else "prompt.send-current",
            subject = SubjectId(if (generateNew) "generated-prompt" else "current-prompt"),
            to = composer,
            requires = listOf(
                Gate("provider.confirmed", livesAt = providerPage) {
                    sendGateOpen(controller.workspace.state.value)
                },
            ),
            emphasis = ActEmphasis.Heroic,
            perform = {
                controller.send(generateNew = generateNew)
                Outcome.Done
            },
        )
        when (val state = act.engage()) {
            is ActState.Blocked -> escortRegistry.escortTo(state.gate.livesAt.value)
            else -> Unit
        }
    }

    fun perform(entry: OrbEntry) {
        when (entry.action) {
            OrbAction.OpenProvider -> scope.launch { openProviderThroughAct() }
            OrbAction.Retry -> runCatching { controller.workspace.open(prompt.provider) }.onFailure { controller.workspace.closeBrowser() }
            OrbAction.SignedIn -> scope.launch { confirmThroughAct() }
            // The composer point is a fraction of the page's viewport: the keyboard must be gone before it is used.
            OrbAction.Generate -> scope.launch { settleViewport(); sendThroughAct(generateNew = true) }
            OrbAction.SendCurrent -> scope.launch { settleViewport(); sendThroughAct(generateNew = false) }
            // Every time the text area opens it shows a new premise (generated, never sent).
            OrbAction.Prompt -> if (editingRecipe) { editingRecipe = false } else if (addingChunk) { addingChunk = false } else { orb.openDialog(); scope.launch { controller.generateSelected(controller.workspace.session()) } }
            OrbAction.NewPrompt -> {
                // The long-press preview must put its result somewhere visible; it never dispatches.
                if (!orb.dialogOpen) orb.openDialog()
                scope.launch { controller.generateSelected(controller.workspace.session()) }
            }
            OrbAction.Places -> orb.openPlaces()
            // The page's own history, never a send. A sign-in pop-up closes first.
            OrbAction.Back -> if (popup != null) host.closePopup() else host.goBack()
            OrbAction.Reload -> host.reload()
            OrbAction.Sending -> Unit
            OrbAction.Keep -> controller.toggleFavorite()
            OrbAction.Like -> controller.vote(1)
            OrbAction.Dislike -> controller.vote(-1)
            OrbAction.LikeImage -> { imageVote = 1; saveImageReview() }
            OrbAction.DislikeImage -> { imageVote = -1; saveImageReview() }
            OrbAction.LinkImage -> { choosingImagePrompt = true; orb.openDialog() }
            OrbAction.CloseImageReview -> closeImageReview()
            OrbAction.ReviewFeedback -> {
                if (reviewingFeedback) { reviewingFeedback = false; orb.collapse() }
                else { addingChunk = false; reviewingFeedback = true; orb.openDialog() }
            }
            OrbAction.SwitchProvider -> entry.arg?.let(controller::setProvider)
            OrbAction.OpenBookmark -> entry.arg?.let(host::loadUrl)
            OrbAction.SaveBookmark -> {
                val ok = bookmarks.add(host.currentUrl())
                saved = bookmarks.all()
                Toast.makeText(context, if (ok) "Page saved" else "Only an https page that is not already saved can be saved", Toast.LENGTH_SHORT).show()
            }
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
            OrbAction.LearnDownloader -> {
                val automation = host as? DownloadAutomationHost
                if (automation == null || !automation.beginDownloadLearning()) {
                    Toast.makeText(context, "Site downloader learning is unavailable until the provider session is confirmed and the Gecko automation channel is ready.", Toast.LENGTH_LONG).show()
                }
            }
            OrbAction.CancelLearning -> (host as? DownloadAutomationHost)?.cancelDownloadLearning()
            OrbAction.ValidateDownloader -> if ((host as? DownloadAutomationHost)?.validateDownloadWorkflow() != true)
                Toast.makeText(context, "Target a distinct third image before validating.", Toast.LENGTH_LONG).show()
            OrbAction.SelectBatchImages -> if ((host as? DownloadAutomationHost)?.beginBatchSelection() != true)
                Toast.makeText(context, "The downloader must pass calibration before batch selection.", Toast.LENGTH_LONG).show()
            OrbAction.RunBatch -> if ((host as? DownloadAutomationHost)?.runBatch() != true)
                Toast.makeText(context, "Select at least one uniquely identifiable image before starting the batch.", Toast.LENGTH_LONG).show()
            OrbAction.ClearBatchSelection -> (host as? DownloadAutomationHost)?.clearBatchSelection()
            OrbAction.CancelBatchSelection -> (host as? DownloadAutomationHost)?.cancelBatchSelection()
            OrbAction.RetryBatchItem -> if ((host as? DownloadAutomationHost)?.retryFailedBatchItem() != true)
                Toast.makeText(context, "The failed image could not be retried.", Toast.LENGTH_LONG).show()
            OrbAction.SkipBatchItem -> if ((host as? DownloadAutomationHost)?.skipFailedBatchItem() != true)
                Toast.makeText(context, "The failed image could not be skipped.", Toast.LENGTH_LONG).show()
            OrbAction.CancelBatch -> (host as? DownloadAutomationHost)?.cancelBatchRun()
            OrbAction.DesktopView -> if (!host.setDesktopMode(!host.isDesktopMode())) Toast.makeText(context, "Desktop view is unavailable for this page host.", Toast.LENGTH_LONG).show()
            OrbAction.ChooseDownloadFolder -> downloadFolderPicker.launch(null)
            OrbAction.RunStudy -> scope.launch { study.start("5", "481", "17,47,89,131", Providers.get(prompt.provider)?.name ?: prompt.provider, "unspecified", "{}") }
            OrbAction.ExportBlind -> study.blindText()?.let { onShare("blind.json", it)?.let(controller::report) }
            OrbAction.ExportKey -> study.keyText()?.let { onShare("key.json", it)?.let(controller::report) }
        }
    }

    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val dialog = remember(screenWidth) {
        OrbDialog(width = screenWidth - 32.dp, height = null) { _ -> DialogInk {
            if (choosingImagePrompt && imageDigest != null) ImagePromptChoice(controller, imageDigest.orEmpty(), ws.provider, imageDispatch) { id ->
                imageDispatch = id
                openImageText()
                if (imageVote != null) saveImageReview()
            }
            else if (reviewingFeedback) FeedbackDialogContent(controller)
            else if (editingRecipe) RecipeDialogContent(controller, onDone = { editingRecipe = false })
            else PromptDialogContent(controller = controller, addingChunk = addingChunk, onAddingChunk = { addingChunk = it }, onRecipe = { editingRecipe = true })
        } }
    }
    // Guidance owns its measured strip; the live site's entire remaining rectangle is unobscured.
    // The page and orb still share exactly the same viewport, including during composer targeting.
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Guidance(guidance(ws, prompt.provider), prompt.provider)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(providerView) { ProviderPage(providerView, orb, workflowIcon) { if (imageDigest != null) closeImageReview() else dropSequence++ } }
            OrbShell(
                state = orb,
                sheetClearance = 0.dp,
                atFullHeight = false,
                actions = entries.map { entry ->
                    val url = when (entry.action) {
                        OrbAction.SwitchProvider -> Providers.get(entry.arg)?.url
                        OrbAction.OpenBookmark -> entry.arg
                        else -> null
                    }
                    entry.toButton(BookmarkIcons.origin(url)?.let(siteIcons::get))
                },
                icon = workflowIcon,
                fillOpacity = 0f,
                dialog = dialog,
                onAction = { button ->
                    val entry = OrbEntry.of(button)
                    // Opening the dialog or the saved places keeps the orb open, and so does anything done from inside the dialog.
                    val staysOpen = imageDigest != null || entry.action == OrbAction.Prompt || entry.action == OrbAction.NewPrompt || entry.action == OrbAction.Places || entry.action == OrbAction.ReviewFeedback || orb.dialogOpen
                    if (!staysOpen) orb.collapse()
                    perform(entry)
                },
                onDrop = {
                    closeImageReview()
                    val target = orbTarget()
                    // Before confirmation a drop on the box offers the check; it never confirms by itself.
                    if (target != null && !ws.authorized && ws.confirmEnabled && popup == null) {
                        val sequence = dropSequence
                        host.hover(target) { kind ->
                            if (sequence == dropSequence && kind == HoverKind.TEXT && !orb.expanded) orb.toggle()
                        }
                    }
                    if (target != null && ws.authorized && !prompt.sending && popup == null) {
                        if (downloadLearning.phase == DownloadLearningStatus.Phase.CALIBRATING ||
                            downloadLearning.phase == DownloadLearningStatus.Phase.SELECTING_BATCH
                        ) {
                            val automation = host as? DownloadAutomationHost
                            if (automation != null) automation.inspectPageElementAt(target) { element ->
                                if (element == null) Toast.makeText(context, "The Orb could not identify one unique semantic page element. Drop it directly on an image or control.", Toast.LENGTH_LONG).show()
                            }
                        } else {
                            val sequence = dropSequence
                            host.hover(target) { kind ->
                                if (sequence != dropSequence) return@hover
                                if (kind == HoverKind.TEXT) host.retargetComposer(target) { ok ->
                                    Toast.makeText(context, if (ok) "Prompt box selected." else "That box was not selected. It must be an empty prompt box.", Toast.LENGTH_SHORT).show()
                                } else host.inspectImage(target) { digest ->
                                    if (sequence == dropSequence && digest != null && controller.workspace.state.value.authorized) {
                                        val previous = controller.state.value.evidence.photos.firstOrNull { it.digest == digest }
                                        imageDigest = digest
                                        imageDispatch = previous?.attribution?.id
                                        imageVote = previous?.vote
                                        imageReview = previous?.reason.orEmpty()
                                        openImageText()
                                    }
                                }
                            }
                        }
                    }
                },
                promptHint = when {
                    imageDigest != null -> "Review this image"
                    downloadLearning.phase == DownloadLearningStatus.Phase.CALIBRATING ->
                        if (downloadLearning.calibrationTarget != null) "Calibration image targeted" else "Drop Orb on a third image"
                    downloadLearning.phase == DownloadLearningStatus.Phase.SELECTING_BATCH ->
                        "Batch selection: " + downloadLearning.selectedImages.size + " images. Drop Orb to add more"
                    downloadLearning.phase == DownloadLearningStatus.Phase.READY ||
                        downloadLearning.phase == DownloadLearningStatus.Phase.COMPLETE -> "Select images for batch"
                    downloadLearning.phase == DownloadLearningStatus.Phase.RUNNING_CALIBRATION -> "Validating downloader"
                    downloadLearning.phase == DownloadLearningStatus.Phase.RUNNING_BATCH ->
                        "Downloading " + downloadLearning.completedItems + " of " + downloadLearning.totalItems
                    downloadLearning.phase == DownloadLearningStatus.Phase.FAILED && downloadLearning.failedIndex != null ->
                        "Batch paused at image " + (downloadLearning.failedIndex!! + 1)
                    else -> "Prompt"
                },
                promptText = imageReview.takeIf { imageDigest != null },
                onPromptTextChange = { imageReview = it.take(Feedback.MAX_REASON) },
                onSubmitPrompt = { text ->
                    if (imageDigest != null) { imageReview = text.take(Feedback.MAX_REASON); saveImageReview() }
                },
            )
            popup?.let { SignInWindow(it, host::closePopup) }
        }
    }
}

/** The gap between two hit tests under the orb. */
private const val HOVER_INTERVAL_MS = 250L

/**
 * What to do now, in words, for the moments the screen would otherwise show nothing useful (a blank or still-loading
 * page, no provider open, waiting on sign-in, or reviewing images. Guidance is measured outside
 * the provider viewport, so even dynamically changing site controls cannot overlap it.
 */
private const val GUIDANCE_BLANK = "The page came up blank. Tap the orb, then the circular arrow, to try again."
private const val GUIDANCE_CONFIRM = "Sign in, then drag the orb inside the empty prompt box. Tap the orb, then the check."
private const val GUIDANCE_REVIEW = "Drag the orb onto a generated image to review it."

private fun openGuidance(name: String) = "Tap the orb, then the globe, to open $name."
private fun loadingGuidance(name: String) = "Loading $name. If this stays white, tap the orb and refresh."

/** Keep the guidance strip outside the page, including after sign-in. */
fun guidance(ws: WorkspaceState, provider: String): String {
    val name = Providers.get(provider)?.name ?: provider
    return when {
        ws.provider == null -> openGuidance(name)
        ws.blank -> GUIDANCE_BLANK
        ws.authorized -> GUIDANCE_REVIEW
        ws.confirmEnabled -> GUIDANCE_CONFIRM
        else -> loadingGuidance(name)
    }
}

/**
 * Measure every possible message at the same width and font scale. Changing sign-in state must not
 * resize the browser viewport after the composer point was selected. Invisible sizing text has no
 * semantics and the real chip never shares space with provider content.
 */
@Composable
private fun Guidance(text: String, provider: String) {
    val name = Providers.get(provider)?.name ?: provider
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        for (sample in listOf(openGuidance(name), loadingGuidance(name), GUIDANCE_BLANK, GUIDANCE_CONFIRM, GUIDANCE_REVIEW)) {
            Text(sample, modifier = Modifier.alpha(0f).clearAndSetSemantics {}.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
        Surface(Modifier.testTag("provider-guidance"), shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            Text(text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** The orb's dialog is not a Material surface, so it sets no content colour: untinted icons and text would draw black on it. */
@Composable
internal fun DialogInk(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)

/** The page under the orb. Any touch on it fades the orb (a double tap on the orb brings it back); the touch is never consumed. */
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun ProviderPage(view: View, orb: OrbState, backdropIcon: OrbIcon, onTouch: () -> Unit) {
    AndroidView(
        factory = { view },
        update = { it.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) { onTouch(); orb.appTouched() }; false } },
        modifier = Modifier.fillMaxSize().testTag("provider-web")
            .orbBackdrop(orb, backdropIcon)
            .conveyGateLocation(ElementId("provider.page")),
    )
}

/** The pop-up window of a provider page (OAuth sign-in), full over the page; closes by its chip or the page's own window.close(). */
@Composable
private fun SignInWindow(popup: View, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize().padding(8.dp).testTag("popup-window"), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ConveyChip(label = { Text("Close sign-in") }, onClick = onClose)
            }
            key(popup) { AndroidView(factory = { popup }, modifier = Modifier.weight(1f).fillMaxWidth()) }
        }
    }
}
