package com.hereliesaz.infiniteprompts

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The floating prompt panel, after the console sheet and orb of HereLiesAz/ideaz: a sheet anchored to the bottom of
 * the window over the live page, with a handle that taps or drags between detents, and a draggable orb that brings
 * it back when hidden. Pure presentation: no detent grants or removes the right to send (Workspace and
 * PromptController own that).
 */
enum class SheetDetent {
    /** Only the orb; the whole page is reachable. */
    HIDDEN,

    /** The handle and a status line. */
    PEEK,

    /** About half the window: the full panel. */
    HALF,

    /** Nearly the whole window. */
    FULL,
}

/** Where the sheet is and how to move it. */
class SheetController(initial: SheetDetent = SheetDetent.HALF) {
    var detent by mutableStateOf(initial)
        private set

    fun snapTo(to: SheetDetent) { detent = to }
    fun expand() = snapTo(when (detent) { SheetDetent.HIDDEN -> SheetDetent.PEEK; SheetDetent.PEEK -> SheetDetent.HALF; else -> SheetDetent.FULL })
    fun collapse() = snapTo(when (detent) { SheetDetent.FULL -> SheetDetent.HALF; SheetDetent.HALF -> SheetDetent.PEEK; else -> SheetDetent.HIDDEN })
    /** The provider bar's Hide/Show prompts button. */
    fun toggle() = snapTo(if (detent == SheetDetent.HIDDEN) SheetDetent.HALF else SheetDetent.HIDDEN)
}

internal val SHEET_HANDLE = 24.dp
internal val SHEET_PEEK = 76.dp
private val ORB_SIZE = 56.dp
private val ORB_MARGIN = 16.dp
private val DRAG_THRESHOLD = 40.dp

internal fun sheetHeight(detent: SheetDetent, available: Dp): Dp = when (detent) {
    SheetDetent.HIDDEN -> 0.dp
    SheetDetent.PEEK -> SHEET_PEEK
    SheetDetent.HALF -> available * 0.5f
    SheetDetent.FULL -> available * 0.9f
}

/**
 * Lays the sheet (and the orb, while hidden) over its parent. [content] runs inside the sheet's column below the
 * handle, only at PEEK or taller; it is told the detent so PEEK can show a status line instead of the whole panel.
 */
@Composable
fun SheetHost(controller: SheetController, modifier: Modifier = Modifier, content: @Composable ColumnScope.(SheetDetent) -> Unit) {
    BoxWithConstraints(modifier) {
        val detent = controller.detent
        val height by animateDpAsState(sheetHeight(detent, maxHeight), label = "sheetHeight")
        val current = rememberUpdatedState(controller)
        if (detent != SheetDetent.HIDDEN) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height).testTag("prompt-sheet"),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column {
                    Handle(
                        expanded = detent > SheetDetent.PEEK,
                        onTap = { if (current.value.detent <= SheetDetent.PEEK) current.value.expand() else current.value.collapse() },
                        onDrag = { up -> if (up) current.value.expand() else current.value.collapse() },
                    )
                    content(detent)
                }
            }
        } else Orb(onTap = { current.value.snapTo(SheetDetent.HALF) }, maxWidth = maxWidth, maxHeight = maxHeight)
    }
}

@Composable
private fun Handle(expanded: Boolean, onTap: () -> Unit, onDrag: (up: Boolean) -> Unit) {
    val threshold = with(LocalDensity.current) { DRAG_THRESHOLD.toPx() }
    Box(
        Modifier.fillMaxWidth().height(SHEET_HANDLE).testTag("sheet-handle")
            .pointerInput(threshold) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total <= -threshold) onDrag(true) else if (total >= threshold) onDrag(false) },
                    onVerticalDrag = { change, amount -> change.consume(); total += amount },
                )
            }
            .clickable(onClickLabel = if (expanded) "Shrink the prompt panel" else "Grow the prompt panel", role = Role.Button, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, CircleShape)) }
}

/** A draggable circle that restores the hidden panel. It rests at the bottom end and stays inside the window. */
@Composable
private fun Orb(onTap: () -> Unit, maxWidth: Dp, maxHeight: Dp) {
    val density = LocalDensity.current
    val rangeX = with(density) { (maxWidth - ORB_SIZE - ORB_MARGIN * 2).toPx() }.coerceAtLeast(0f)
    val rangeY = with(density) { (maxHeight - ORB_SIZE - ORB_MARGIN * 2).toPx() }.coerceAtLeast(0f)
    var x by remember { mutableStateOf(rangeX) }
    var y by remember { mutableStateOf(rangeY) }
    Box(Modifier.fillMaxWidth().height(maxHeight)) {
        Surface(
            modifier = Modifier
                .padding(ORB_MARGIN)
                .offset { IntOffset(x.coerceIn(0f, rangeX).roundToInt(), y.coerceIn(0f, rangeY).roundToInt()) }
                .size(ORB_SIZE)
                .testTag("orb")
                .pointerInput(rangeX, rangeY) {
                    detectDragGestures { change, drag -> change.consume(); x = (x + drag.x).coerceIn(0f, rangeX); y = (y + drag.y).coerceIn(0f, rangeY) }
                }
                .clickable(onClickLabel = "Show the prompt panel", role = Role.Button, onClick = onTap),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            tonalElevation = 8.dp,
        ) { Box(contentAlignment = Alignment.Center) { Text("∞", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleLarge) } }
    }
}
