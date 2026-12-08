package com.hereliesaz.infiniteprompts

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import compose.conveyance.ConveySystem

/** The IDEaz palette (app/ui/theme there): black, greys, white. Amber is the orb's Hero and lives in convey (`OrbAmber`). */
val Black = Color(0xFF000000)
val DarkGrey = Color(0xFF1A1A1A)
val MediumGrey = Color(0xFF6E6E6E)
val LightGrey = Color(0xFFB0B0B0)
val White = Color(0xFFFFFFFF)

/** Monochromatic and dark, as the product is; every convey element reads its motion from the one [ConveySystem]. */
@Composable
fun InfinitePromptsTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = White, onPrimary = Black,
        background = Black, onBackground = White,
        surface = DarkGrey, onSurface = White,
        surfaceVariant = DarkGrey, onSurfaceVariant = LightGrey,
        outline = MediumGrey,
    ),
) { ConveySystem { content() } }
