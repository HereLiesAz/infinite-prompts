package com.hereliesaz.infiniteprompts

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import compose.conveyance.ConveyWeight
import compose.conveyance.orb.OrbButton
import compose.conveyance.orb.OrbIcon

/**
 * Every action the orb can offer. Icon-only: the label is the accessibility description, never drawn. One Heroic at a
 * time (the manifesto's `emphasis.hero-of-the-hill`). Nothing here sends by itself: [Generate], [SendCurrent] and the
 * prompt pill are the user's explicit press and go through `PromptController.send`.
 */
enum class OrbAction(val label: String, val weight: ConveyWeight, val icon: ImageVector, val destructive: Boolean = false) {
    OpenProvider("Open provider", ConveyWeight.Heroic, Icons.Filled.Language),
    Retry("Retry", ConveyWeight.Heroic, Icons.Filled.Refresh),
    SignedIn("I'm signed in", ConveyWeight.Heroic, Icons.Filled.Check),
    Generate("Generate and send", ConveyWeight.Heroic, Icons.Filled.AutoAwesome),
    Sending("Sending", ConveyWeight.Heroic, Icons.Filled.HourglassTop),
    /** A fresh premise in the text box. Never sends; secondary while the editor is open. */
    NewPrompt("Another premise", ConveyWeight.Secondary, Icons.Filled.Casino),
    Prompt("Write a prompt", ConveyWeight.Primary, Icons.Filled.Chat),
    SendCurrent("Send prompt", ConveyWeight.Heroic, Icons.AutoMirrored.Filled.Send),
    Back("Back", ConveyWeight.Secondary, Icons.AutoMirrored.Filled.ArrowBack),
    Reload("Refresh the page", ConveyWeight.Secondary, Icons.Filled.Refresh),
    Places("Saved places", ConveyWeight.Secondary, Icons.Filled.Star),
    Keep("Keep this prompt", ConveyWeight.Secondary, Icons.Filled.Star),
    Like("Like this prompt", ConveyWeight.Secondary, Icons.Filled.ThumbUp),
    Dislike("Dislike this prompt", ConveyWeight.Secondary, Icons.Filled.ThumbDown),
    ReviewFeedback("Review prompt and photo feedback", ConveyWeight.Secondary, Icons.Filled.Feedback),
    LikeImage("Like selected image", ConveyWeight.Primary, Icons.Filled.Add),
    DislikeImage("Dislike selected image", ConveyWeight.Primary, Icons.Filled.Remove),
    LinkImage("Choose originating prompt", ConveyWeight.Secondary, Icons.Filled.Link),
    CloseImageReview("Close image review", ConveyWeight.Secondary, Icons.Filled.Close),
    /** One entry per image generator we link into (the favorites); the argument is the provider id. */
    SwitchProvider("Switch provider", ConveyWeight.Secondary, Icons.Filled.Language),
    /** A page the user saved: the argument is its https URL. */
    OpenBookmark("Open saved page", ConveyWeight.Secondary, Icons.Filled.BookmarkBorder),
    SaveBookmark("Save this page", ConveyWeight.Secondary, Icons.Filled.BookmarkAdd),
    ChangeSource("Change source", ConveyWeight.Secondary, Icons.Filled.SwapHoriz),
    ChangeMechanism("Change mechanism", ConveyWeight.Secondary, Icons.Filled.Tune),
    InstallModel("Install the on-device model", ConveyWeight.Secondary, Icons.Filled.Download),
    LoadModel("Load the on-device model", ConveyWeight.Secondary, Icons.Filled.Download),
    LinkDownload("Link the latest download to the last prompt sent", ConveyWeight.Secondary, Icons.Filled.Link),
    RemoveDownload("Remove the latest download record", ConveyWeight.Secondary, Icons.Filled.Delete, destructive = true),
    LearnDownloader("Learn this site's downloader", ConveyWeight.Secondary, Icons.Filled.Download),
    CancelLearning("Cancel downloader learning", ConveyWeight.Secondary, Icons.Filled.Delete, destructive = true),
    ValidateDownloader("Validate downloader on a third image", ConveyWeight.Heroic, Icons.Filled.Check),
    SelectBatchImages("Select images for batch", ConveyWeight.Secondary, Icons.Filled.Add),
    RunBatch("Download selected images", ConveyWeight.Heroic, Icons.Filled.Download),
    ClearBatchSelection("Clear selected images", ConveyWeight.Secondary, Icons.Filled.Close),
    CancelBatchSelection("Cancel image selection", ConveyWeight.Secondary, Icons.Filled.Close),
    RetryBatchItem("Retry failed image", ConveyWeight.Heroic, Icons.Filled.Refresh),
    SkipBatchItem("Skip failed image", ConveyWeight.Secondary, Icons.Filled.PlayArrow),
    CancelBatch("Cancel batch", ConveyWeight.Secondary, Icons.Filled.Delete, destructive = true),
    DesktopView("Switch to desktop view", ConveyWeight.Secondary, Icons.Filled.Language),
    ChooseDownloadFolder("Choose download folder", ConveyWeight.Secondary, Icons.Filled.Download),
    RunStudy("Run the artistic quality study", ConveyWeight.Secondary, Icons.Filled.PlayArrow),
    ExportBlind("Export the study's blind packet", ConveyWeight.Secondary, Icons.Filled.FileDownload),
    ExportKey("Export the study's private key", ConveyWeight.Secondary, Icons.Filled.Key),
}

/** One button: an action, an optional argument (a provider id) and the label this moment gives it. */
data class OrbEntry(val action: OrbAction, val arg: String? = null, val label: String = action.label) {
    val id: String get() = if (arg == null) action.name else "${action.name}:$arg"

    /** Render the cached site icon if available, retaining the accessible label and monogram fallback. */
    fun toButton(siteIcon: Bitmap? = null): OrbButton {
        val icon = when (action) {
            // An image generator or saved page: cached favicon, otherwise its monogram.
            OrbAction.SwitchProvider, OrbAction.OpenBookmark -> {
                val initial = when (action) {
                    OrbAction.SwitchProvider -> (Providers.get(arg.orEmpty())?.name ?: "?").take(1)
                    else -> bookmarkLabel(arg.orEmpty()).take(1).uppercase()
                }
                OrbIcon.Draw.keyed(siteIcon ?: id) { ink ->
                    if (siteIcon != null) {
                        Image(siteIcon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(26.dp))
                    } else Box(Modifier.size(26.dp).border(1.5.dp, ink, CircleShape), contentAlignment = Alignment.Center) {
                        Text(initial, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            else -> OrbIcon.Vector(action.icon)
        }
        // The hero says in words what it does: a bare icon (a check, say) does not.
        // A long press on the send hero is an explicit, non-dispatching preview. The ordinary press still sends.
        val longPress = if (action == OrbAction.Generate) OrbButton(
            id = OrbAction.NewPrompt.name,
            label = "Generate a premise only",
            weight = ConveyWeight.Primary,
            icon = OrbIcon.Vector(Icons.Filled.Casino),
        ) else null
        return OrbButton(id, label, action.weight, icon, longPress = longPress, destructive = action.destructive,
            caption = if (action.weight == ConveyWeight.Heroic) label else null)
    }

    companion object {
        fun of(button: OrbButton): OrbEntry {
            val name = button.id.substringBefore(':')
            return OrbEntry(OrbAction.valueOf(name), button.id.substringAfter(':', "").ifEmpty { null }, button.label)
        }
    }
}

/** What decides which actions are pertinent now. Pure, so the table is testable without a screen. */
data class OrbContext(
    val providerOpen: Boolean,
    val blank: Boolean,
    val confirmEnabled: Boolean,
    val authorized: Boolean,
    val sending: Boolean,
    val placesOpen: Boolean,
    val canGoBack: Boolean = false,
    val provider: String = "",
    val hasPremise: Boolean = false,
    val favorited: Boolean = false,
    val vote: Int? = null,
    val mode: String = "pattern",
    val family: String = "any",
    val modelInstalled: Boolean = false,
    val modelLoaded: Boolean = false,
    val modelBusy: Boolean = false,
    val hasUnlinkedDownload: Boolean = false,
    val hasDispatch: Boolean = false,
    val hasDownload: Boolean = false,
    val studyRunning: Boolean = false,
    val hasBlind: Boolean = false,
    val hasKey: Boolean = false,
    val bookmarks: List<String> = emptyList(),
    /** The orb's dialog is open. */
    val dialogOpen: Boolean = false,
    /** The premise field is temporarily being used to add a saved suffix chunk. */
    val addingChunk: Boolean = false,
    /** The dialog shows the recipe, not the premise. */
    val editingRecipe: Boolean = false,
    /** Local review never grants generation or submission authorization. */
    val reviewingFeedback: Boolean = false,
    val hasFeedback: Boolean = false,
    val reviewingImage: Boolean = false,
    val imageVote: Int? = null,
    val learningDownloader: Boolean = false,
    val supportsDownloadAutomation: Boolean = false,
    val downloadPhase: DownloadLearningStatus.Phase = DownloadLearningStatus.Phase.IDLE,
    val hasCalibrationTarget: Boolean = false,
    val selectedBatchImages: Int = 0,
    val failedBatchItem: Boolean = false,
    val desktopMode: Boolean = false,
)

/**
 * The orb's center: the task it is on, else what it is over, else the app's own mark. Ordered most specific first.
 * [hover] is only honoured where dropping would do something: a text box once sign-in can be or has been confirmed,
 * an image once it has been confirmed.
 */
fun orbWorkflowIconKey(
    imageReviewActive: Boolean,
    feedbackReviewActive: Boolean,
    dialogOpen: Boolean,
    hover: HoverKind = HoverKind.NONE,
    authorized: Boolean = false,
    confirmEnabled: Boolean = false,
): String = when {
    imageReviewActive -> "image-review"
    feedbackReviewActive -> "feedback-review"
    dialogOpen -> "premise-editor"
    hover == HoverKind.TEXT && (authorized || confirmEnabled) -> "text-target"
    hover == HoverKind.IMAGE && authorized -> "image-target"
    else -> "app"
}

/** Whether a send may be attempted. Not `confirmEnabled`: that is true only while sign-in is still unconfirmed. */
fun sendGateOpen(ws: WorkspaceState): Boolean = ws.authorized

/** The grammar always; the model's modes only once a model is loaded. */
fun sourceModes(modelLoaded: Boolean): List<String> = if (modelLoaded) listOf("pattern", "lfm", "hybrid", "adaptive") else listOf("pattern")
fun nextSource(mode: String, modelLoaded: Boolean): String = sourceModes(modelLoaded).let { it[(it.indexOf(mode) + 1) % it.size] }
fun mechanisms(): List<String> = listOf("any") + Grammar.families
fun nextMechanism(family: String): String = mechanisms().let { it[(it.indexOf(family) + 1) % it.size] }
fun sourceName(mode: String) = when (mode) { "lfm" -> "graph and model"; "hybrid" -> "hybrid"; "adaptive" -> "adaptive"; else -> "grammar" }

/**
 * Only what is pertinent now, Hero first; whatever cannot be used at this moment is not offered at all. While locked
 * there is no Generate, Prompt or Send: the overlay is locked, not hidden (AGENTS.md), and the one way forward (open,
 * sign-in) is the Hero.
 */
fun orbActions(c: OrbContext): List<OrbEntry> {
    fun e(a: OrbAction, label: String = a.label) = OrbEntry(a, label = label)
    return when {
        c.learningDownloader -> listOf(e(OrbAction.CancelLearning))
        c.downloadPhase == DownloadLearningStatus.Phase.CALIBRATING -> buildList {
            if (c.hasCalibrationTarget) add(e(OrbAction.ValidateDownloader))
            add(e(OrbAction.CancelLearning))
        }
        c.downloadPhase == DownloadLearningStatus.Phase.READY || c.downloadPhase == DownloadLearningStatus.Phase.COMPLETE ->
            listOf(e(OrbAction.SelectBatchImages), e(OrbAction.CancelLearning))
        c.downloadPhase == DownloadLearningStatus.Phase.SELECTING_BATCH -> buildList {
            if (c.selectedBatchImages > 0) {
                add(e(OrbAction.RunBatch, "Download " + c.selectedBatchImages + " selected images"))
                add(e(OrbAction.ClearBatchSelection))
            }
            add(e(OrbAction.CancelBatchSelection))
        }
        c.downloadPhase == DownloadLearningStatus.Phase.RUNNING_CALIBRATION ||
            c.downloadPhase == DownloadLearningStatus.Phase.RUNNING_BATCH -> listOf(e(OrbAction.CancelBatch))
        c.downloadPhase == DownloadLearningStatus.Phase.FAILED && c.failedBatchItem ->
            listOf(e(OrbAction.RetryBatchItem), e(OrbAction.SkipBatchItem), e(OrbAction.CancelBatch))
        c.reviewingImage && c.authorized && !c.sending -> listOf(
            e(OrbAction.LikeImage, if (c.imageVote == 1) "Liked image; save review" else "Like selected image"),
            e(OrbAction.DislikeImage, if (c.imageVote == -1) "Disliked image; save review" else "Dislike selected image"),
            e(OrbAction.LinkImage), e(OrbAction.CloseImageReview),
        )
        c.dialogOpen && c.sending -> listOf(e(OrbAction.Sending))
        c.dialogOpen && c.reviewingFeedback -> listOf(e(OrbAction.ReviewFeedback, "Close feedback"))
        c.dialogOpen && c.editingRecipe -> listOf(e(OrbAction.Prompt, "Return to premise"))
        c.dialogOpen && c.addingChunk -> listOf(e(OrbAction.Prompt, "Return to premise"))
        // The editor owns the orb action state as soon as it opens, before Compose reports text-field focus.
        // This prevents the background Generate-and-send action from replacing the user's edited premise.
        c.dialogOpen -> generationActions(c)
        c.placesOpen -> buildList {
            // Each image generator the app links into (but the one already open), then the user's saved pages, then the save button.
            for (p in Providers.all.values) if (p.id != c.provider) add(OrbEntry(OrbAction.SwitchProvider, p.id, "Switch to ${p.name}"))
            if (c.providerOpen) {
                for (u in c.bookmarks) add(OrbEntry(OrbAction.OpenBookmark, u, "Open ${bookmarkLabel(u)}"))
                add(e(OrbAction.SaveBookmark))
                add(e(OrbAction.ChooseDownloadFolder))
            }
        }
        c.sending -> listOf(e(OrbAction.Sending))
        c.blank -> buildList { add(e(OrbAction.Retry)); if (c.canGoBack) add(e(OrbAction.Back)); add(e(OrbAction.Places)); if (c.hasFeedback || c.hasDispatch) add(e(OrbAction.ReviewFeedback)) }
        !c.providerOpen -> buildList { add(e(OrbAction.OpenProvider)); add(e(OrbAction.Places)); if (c.hasFeedback || c.hasDispatch) add(e(OrbAction.ReviewFeedback)) }
        else -> buildList {
            if (c.authorized) {
                add(e(OrbAction.Generate)); if (!c.dialogOpen) add(e(OrbAction.Prompt))
            } else if (c.confirmEnabled) add(e(OrbAction.SignedIn))
            if (c.canGoBack) add(e(OrbAction.Back))
            add(e(OrbAction.Reload))
            if (c.authorized && c.supportsDownloadAutomation) add(e(OrbAction.LearnDownloader))
            add(e(OrbAction.DesktopView, if (c.desktopMode) "Switch to mobile view" else "Switch to desktop view"))
            add(e(OrbAction.Places))
            if (c.hasFeedback || c.hasDispatch || c.hasPremise) add(e(OrbAction.ReviewFeedback))
        }
    }
}

/**
 * What the orb offers while the premise editor is open: send the current edited premise as the Hero, with
 * regeneration as a distinct secondary action, in place of the navigation buttons. Hidden when unusable.
 */
fun generationActions(c: OrbContext): List<OrbEntry> {
    fun e(a: OrbAction, label: String = a.label) = OrbEntry(a, label = label)
    return buildList {
        if (c.authorized && c.hasPremise) {
            add(e(OrbAction.SendCurrent))
        }
        add(e(OrbAction.NewPrompt))
        if (c.authorized && c.hasPremise) {
            add(e(OrbAction.Keep, if (c.favorited) "Unkeep this prompt" else "Keep this prompt"))
            add(e(OrbAction.Like, if (c.vote == 1) "Withdraw the like" else "Like this prompt"))
            add(e(OrbAction.Dislike, if (c.vote == -1) "Withdraw the dislike" else "Dislike this prompt"))
        }
        if (c.hasPremise || c.hasFeedback || c.hasDispatch) add(e(OrbAction.ReviewFeedback))
        if (c.modelLoaded) add(e(OrbAction.ChangeSource, "Source: ${sourceName(c.mode)}. Change it"))
        if (c.mode != "lfm") add(e(OrbAction.ChangeMechanism, "Mechanism: ${c.family}. Change it"))
        // Offered in every mode: the other sources only appear once a model is loaded.
        if (!c.modelBusy) {
            if (!c.modelInstalled) add(e(OrbAction.InstallModel)) else if (!c.modelLoaded) add(e(OrbAction.LoadModel))
        }
        if (c.hasUnlinkedDownload && c.hasDispatch) add(e(OrbAction.LinkDownload))
        if (c.hasDownload) add(e(OrbAction.RemoveDownload))
        if (c.authorized && c.modelLoaded && !c.studyRunning) add(e(OrbAction.RunStudy))
        if (c.hasBlind && !c.studyRunning) add(e(OrbAction.ExportBlind))
        if (c.hasKey && !c.studyRunning) add(e(OrbAction.ExportKey))
    }
}

/** A saved page's short name: its host without "www.". */
fun bookmarkLabel(url: String): String = url.substringAfter("://").substringBefore('/').removePrefix("www.")
