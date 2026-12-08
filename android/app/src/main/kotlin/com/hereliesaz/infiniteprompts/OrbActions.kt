package com.hereliesaz.infiniteprompts

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.vector.ImageVector
import compose.conveyance.ConveyWeight
import compose.conveyance.orb.OrbButton
import compose.conveyance.orb.OrbIcon

/** Where a [OrbAction.Place] action leads: a sheet over the page. */
enum class Place(val title: String) { Prompt("Prompt"), Source("Source"), Favorites("Favorites"), Downloads("Downloads"), Study("Study"), Provider("Provider") }

/**
 * Every action the orb can offer. Icon-only: [label] is the accessibility description, never drawn.
 * One Heroic at a time (the manifesto's `emphasis.hero-of-the-hill`); nothing here sends by itself, [Generate] and
 * [SendCurrent] are the user's explicit press and go through `PromptController.send`.
 */
enum class OrbAction(val label: String, val weight: ConveyWeight, val icon: ImageVector, val place: Place? = null, val destructive: Boolean = false) {
    OpenProvider("Open provider", ConveyWeight.Heroic, Icons.Filled.Language),
    Retry("Retry", ConveyWeight.Heroic, Icons.Filled.Refresh),
    SignedIn("I have signed in", ConveyWeight.Heroic, Icons.Filled.Check),
    Generate("Generate and send", ConveyWeight.Heroic, Icons.Filled.AutoAwesome),
    Sending("Sending", ConveyWeight.Heroic, Icons.Filled.HourglassTop),
    Prompt("Write a prompt", ConveyWeight.Primary, Icons.Filled.Chat),
    SendCurrent("Send current prompt", ConveyWeight.Primary, Icons.AutoMirrored.Filled.Send),
    Back("Back", ConveyWeight.Secondary, Icons.AutoMirrored.Filled.ArrowBack),
    Reload("Refresh the page", ConveyWeight.Secondary, Icons.Filled.Refresh),
    Places("Places", ConveyWeight.Secondary, Icons.Filled.Menu),
    CloseBrowser("Close browser", ConveyWeight.Secondary, Icons.Filled.Close, destructive = true),
    PlacePrompt("Premise and votes", ConveyWeight.Secondary, Icons.Filled.Edit, Place.Prompt),
    PlaceSource("Source and mechanism", ConveyWeight.Secondary, Icons.Filled.Tune, Place.Source),
    PlaceFavorites("Favorites", ConveyWeight.Secondary, Icons.Filled.Star, Place.Favorites),
    PlaceDownloads("Downloaded images", ConveyWeight.Secondary, Icons.Filled.Download, Place.Downloads),
    PlaceStudy("Artistic quality study", ConveyWeight.Secondary, Icons.Filled.Science, Place.Study),
    PlaceProvider("Provider", ConveyWeight.Secondary, Icons.Filled.Language, Place.Provider);

    fun toButton() = OrbButton(name, label, weight, OrbIcon.Vector(icon), destructive = destructive)

    companion object {
        fun of(button: OrbButton): OrbAction = valueOf(button.id)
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
)

/**
 * Only what is pertinent now, Hero first. While locked there is no Generate, no Prompt and no SendCurrent at all: the
 * overlay is locked, not hidden (AGENTS.md), and the one way forward (open, sign-in) is the Hero.
 */
fun orbActions(c: OrbContext): List<OrbAction> = when {
    c.placesOpen -> buildList {
        add(OrbAction.PlacePrompt); add(OrbAction.PlaceSource); add(OrbAction.PlaceFavorites); add(OrbAction.PlaceDownloads)
        if (c.authorized) add(OrbAction.PlaceStudy)
        add(OrbAction.PlaceProvider)
    }
    c.sending -> listOf(OrbAction.Sending)
    c.blank -> listOf(OrbAction.Retry, OrbAction.Back, OrbAction.Places)
    !c.providerOpen -> listOf(OrbAction.OpenProvider, OrbAction.Places)
    !c.authorized -> if (c.confirmEnabled) listOf(OrbAction.SignedIn, OrbAction.Back, OrbAction.Reload, OrbAction.Places, OrbAction.CloseBrowser) else listOf(OrbAction.Back, OrbAction.Reload, OrbAction.Places, OrbAction.CloseBrowser)
    else -> listOf(OrbAction.Generate, OrbAction.Prompt, OrbAction.SendCurrent, OrbAction.Back, OrbAction.Reload, OrbAction.Places)
}
