package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Menu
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
    SignedIn("I have signed in", ConveyWeight.Heroic, Icons.Filled.Check),
    Generate("Generate and send", ConveyWeight.Heroic, Icons.Filled.AutoAwesome),
    Sending("Sending", ConveyWeight.Heroic, Icons.Filled.HourglassTop),
    Prompt("Write a prompt", ConveyWeight.Primary, Icons.Filled.Chat),
    SendCurrent("Send current prompt", ConveyWeight.Primary, Icons.AutoMirrored.Filled.Send),
    Back("Back", ConveyWeight.Secondary, Icons.AutoMirrored.Filled.ArrowBack),
    Reload("Refresh the page", ConveyWeight.Secondary, Icons.Filled.Refresh),
    Places("More", ConveyWeight.Secondary, Icons.Filled.Menu),
    CloseBrowser("Close browser", ConveyWeight.Secondary, Icons.Filled.Close, destructive = true),
    Keep("Keep this prompt", ConveyWeight.Secondary, Icons.Filled.Star),
    Like("Like this prompt", ConveyWeight.Secondary, Icons.Filled.ThumbUp),
    Dislike("Dislike this prompt", ConveyWeight.Secondary, Icons.Filled.ThumbDown),
    /** One entry per image generator we link into (the favorites); the argument is the provider id. */
    SwitchProvider("Switch provider", ConveyWeight.Secondary, Icons.Filled.Language),
    ChangeSource("Change source", ConveyWeight.Secondary, Icons.Filled.SwapHoriz),
    ChangeMechanism("Change mechanism", ConveyWeight.Secondary, Icons.Filled.Tune),
    InstallModel("Install the on-device model", ConveyWeight.Secondary, Icons.Filled.Download),
    LoadModel("Load the on-device model", ConveyWeight.Secondary, Icons.Filled.Download),
    LinkDownload("Link the latest download to the last prompt sent", ConveyWeight.Secondary, Icons.Filled.Link),
    RemoveDownload("Remove the latest download record", ConveyWeight.Secondary, Icons.Filled.Delete, destructive = true),
    RunStudy("Run the artistic quality study", ConveyWeight.Secondary, Icons.Filled.PlayArrow),
    ExportBlind("Export the study's blind packet", ConveyWeight.Secondary, Icons.Filled.FileDownload),
    ExportKey("Export the study's private key", ConveyWeight.Secondary, Icons.Filled.Key),
}

/** One button: an action, an optional argument (a provider id) and the label this moment gives it. */
data class OrbEntry(val action: OrbAction, val arg: String? = null, val label: String = action.label) {
    val id: String get() = if (arg == null) action.name else "${action.name}:$arg"

    fun toButton(): OrbButton {
        val icon = if (action == OrbAction.SwitchProvider) {
            // A saved image generator is a bookmark, told apart from its neighbours by its initial.
            val initial = (Providers.get(arg.orEmpty())?.name ?: "?").take(1)
            OrbIcon.Draw { ink ->
                Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.BookmarkBorder, contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
                    Text(initial, color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else OrbIcon.Vector(action.icon)
        return OrbButton(id, label, action.weight, icon, destructive = action.destructive)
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
)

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
        c.placesOpen -> buildList {
            // The favorites: every image generator the app links into, but the one already open.
            for (p in Providers.all.values) if (p.id != c.provider) add(OrbEntry(OrbAction.SwitchProvider, p.id, "Switch to ${p.name}"))
            if (c.authorized && c.hasPremise) {
                add(e(OrbAction.Keep, if (c.favorited) "Unkeep this prompt" else "Keep this prompt"))
                add(e(OrbAction.Like, if (c.vote == 1) "Withdraw the like" else "Like this prompt"))
                add(e(OrbAction.Dislike, if (c.vote == -1) "Withdraw the dislike" else "Dislike this prompt"))
            }
            if (c.modelLoaded) add(e(OrbAction.ChangeSource, "Source: ${sourceName(c.mode)}. Change it"))
            if (c.mode != "lfm") add(e(OrbAction.ChangeMechanism, "Mechanism: ${c.family}. Change it"))
            if (c.mode != "pattern" && !c.modelBusy) {
                if (!c.modelInstalled) add(e(OrbAction.InstallModel) ) else if (!c.modelLoaded) add(e(OrbAction.LoadModel))
            }
            if (c.hasUnlinkedDownload && c.hasDispatch) add(e(OrbAction.LinkDownload))
            if (c.hasDownload) add(e(OrbAction.RemoveDownload))
            if (c.authorized && c.modelLoaded && !c.studyRunning) add(e(OrbAction.RunStudy))
            if (c.hasBlind && !c.studyRunning) add(e(OrbAction.ExportBlind))
            if (c.hasKey && !c.studyRunning) add(e(OrbAction.ExportKey))
        }
        c.sending -> listOf(e(OrbAction.Sending))
        c.blank -> buildList { add(e(OrbAction.Retry)); if (c.canGoBack) add(e(OrbAction.Back)); add(e(OrbAction.Places)) }
        !c.providerOpen -> listOf(e(OrbAction.OpenProvider), e(OrbAction.Places))
        else -> buildList {
            if (c.authorized) {
                add(e(OrbAction.Generate)); add(e(OrbAction.Prompt))
                if (c.hasPremise) add(e(OrbAction.SendCurrent))
            } else if (c.confirmEnabled) add(e(OrbAction.SignedIn))
            if (c.canGoBack) add(e(OrbAction.Back))
            add(e(OrbAction.Reload)); add(e(OrbAction.Places))
            add(e(OrbAction.CloseBrowser))
        }
    }
}
