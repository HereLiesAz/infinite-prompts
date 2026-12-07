package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The compact floating overlay, after the IDEaz frame of HereLiesAz/ideaz: the real site fills the window and a small
 * draggable card floats over it; hidden, it is a draggable orb. Pure presentation: no state here grants or removes the
 * right to send (Workspace and PromptController own that).
 */
enum class OverlayState {
    /** Only the orb; the whole page is reachable. */
    HIDDEN,

    /** The small card: provider, status, the one next action, premise and send. */
    COMPACT,

    /** The card plus favorites, downloads, mechanism, source and the study, in a bounded scroll. */
    EXPANDED,
}

class OverlayController(initial: OverlayState = OverlayState.COMPACT) {
    var state by mutableStateOf(initial)
        private set

    fun hide() { state = OverlayState.HIDDEN }
    fun show() { state = OverlayState.COMPACT }
    fun toggleExpanded() { state = if (state == OverlayState.EXPANDED) OverlayState.COMPACT else OverlayState.EXPANDED }
}

private val CARD_MAX_WIDTH = 340.dp
private val ORB_SIZE = 48.dp
private val MARGIN = 12.dp

/** Lays the card (or the orb) over its parent. [header] is the drag handle; [body] sits below it. */
@Composable
fun FloatingOverlay(
    controller: OverlayController,
    modifier: Modifier = Modifier,
    header: @Composable RowScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        var size by remember { mutableStateOf(IntSize.Zero) }
        var x by remember { mutableStateOf(-1f) }
        var y by remember { mutableStateOf(-1f) }
        fun clamp(v: Float, extent: Float, outer: Float) = v.coerceIn(0f, (outer - extent).coerceAtLeast(0f))
        val hidden = controller.state == OverlayState.HIDDEN
        val margin = with(density) { MARGIN.toPx() }
        // Rests bottom-centre of the window until first dragged.
        val px = if (x < 0f) (maxW - size.width) / 2f else x
        val py = if (y < 0f) maxH - size.height - margin else y
        val drag = Modifier.pointerInput(maxW, maxH, size) {
            detectDragGestures { change, d ->
                change.consume()
                x = clamp((if (x < 0f) px else x) + d.x, size.width.toFloat(), maxW)
                y = clamp((if (y < 0f) py else y) + d.y, size.height.toFloat(), maxH)
            }
        }
        if (hidden) {
            Surface(
                modifier = Modifier
                    .offset { IntOffset(clamp(if (x < 0f) maxW else x, size.width.toFloat(), maxW).roundToInt(), clamp(if (y < 0f) maxH else y, size.height.toFloat(), maxH).roundToInt()) }
                    .padding(MARGIN)
                    .size(ORB_SIZE)
                    .onSizeChanged { size = it }
                    .testTag("orb")
                    .then(drag)
                    .clickable(onClickLabel = "Show prompts", role = Role.Button, onClick = controller::show),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
            ) { Box(contentAlignment = Alignment.Center) { Text("∞", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleMedium) } }
        } else {
            Surface(
                modifier = Modifier
                    .offset { IntOffset(clamp(px, size.width.toFloat(), maxW).roundToInt(), clamp(py, size.height.toFloat(), maxH).roundToInt()) }
                    .widthIn(max = CARD_MAX_WIDTH)
                    .padding(horizontal = MARGIN)
                    .onSizeChanged { size = it }
                    .testTag("prompt-sheet"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column {
                    Row(Modifier.then(drag).testTag("sheet-handle"), verticalAlignment = Alignment.CenterVertically, content = header)
                    Column(Modifier.heightIn(max = with(density) { (maxH * 0.6f).toDp() }).padding(horizontal = 10.dp).padding(bottom = 8.dp), content = body)
                }
            }
        }
    }
}
