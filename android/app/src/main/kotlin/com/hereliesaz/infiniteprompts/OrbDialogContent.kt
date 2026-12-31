package com.hereliesaz.infiniteprompts

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import compose.conveyance.conveyLongPress
import compose.conveyance.foundation.ConveyChip

/**
 * The body of the orb's dialog: a text area holding the premise and one for the style suffix. It opens on a freshly generated premise.
 * While it is open, the orb's Hero is Send prompt and regeneration is a separate secondary action (see [generationActions]).
 * Nothing here sends: that is the orb's explicit Send prompt press.
 *
 * The whole editor scrolls when the orb has only a short vertical side available.
 * @param onFocus whether the premise or suffix text area has focus.
 * @param addingChunk temporarily reuse the premise editor for a new saved chunk.
 * @param onAddingChunk request entering or leaving that mode.
 */
@Composable
fun PromptDialogContent(
    controller: PromptController,
    onFocus: (Boolean) -> Unit,
    addingChunk: Boolean = false,
    onAddingChunk: (Boolean) -> Unit = {},
) {
    // Collected here, not passed in: the dialog's content outlives the composition that built it, so values captured
    // there would go stale.
    val prompt by controller.state.collectAsState()
    val ws by controller.workspace.state.collectAsState()
    val premise = prompt.premise
    val status = prompt.status
    val authorized = ws.authorized
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var newChunk by remember { mutableStateOf("") }
        var managing by remember { mutableStateOf(false) }
        var chunkError by remember { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        var premiseFocused by remember { mutableStateOf(false) }
        var suffixFocused by remember { mutableStateOf(false) }
        // Switching the purpose of a focused field must also restore the generation controls.
        LaunchedEffect(addingChunk, premiseFocused, suffixFocused) {
            onFocus(!addingChunk && (premiseFocused || suffixFocused))
        }
        LaunchedEffect(addingChunk) {
            if (addingChunk) focus.requestFocus()
            else { newChunk = ""; chunkError = false }
        }
        fun finishChunk() {
            if (newChunk.isBlank() || controller.saveChunk(newChunk)) {
                onAddingChunk(false)
            } else chunkError = true
        }
        OutlinedTextField(
            value = if (addingChunk) newChunk else premise,
            onValueChange = {
                if (addingChunk) { newChunk = it; chunkError = false } else controller.setPremise(it)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 200.dp)
                .focusRequester(focus).onFocusChanged { premiseFocused = it.isFocused },
            placeholder = { Text(if (addingChunk) "Type a chunk" else "Premise") },
            isError = addingChunk && chunkError,
            supportingText = if (addingChunk && chunkError) ({ Text("Use a unique chunk of at most ${SuffixChunks.MAX_LENGTH} characters.") }) else null,
            keyboardOptions = KeyboardOptions(imeAction = if (addingChunk) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { if (addingChunk) finishChunk() }),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChunkStrip(
                chunks = prompt.chunks,
                suffix = prompt.suffix,
                managing = managing,
                adding = addingChunk,
                onManage = { managing = true },
                onToggle = controller::toggleChunk,
                onRemove = controller::deleteChunk,
                onMove = controller::moveChunk,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                when {
                    addingChunk -> finishChunk()
                    managing -> managing = false
                    else -> onAddingChunk(true)
                }
            }) {
                Icon(
                    if (addingChunk || managing) Icons.Filled.Check else Icons.Filled.Add,
                    contentDescription = when {
                        addingChunk -> "Save chunk"
                        managing -> "Finish managing chunks"
                        else -> "Add chunk"
                    },
                )
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The suffix added to every premise. Blank means the standard one.
            OutlinedTextField(
                value = prompt.suffix,
                onValueChange = controller::setSuffix,
                modifier = Modifier.fillMaxWidth().onFocusChanged { suffixFocused = it.isFocused },
                label = { Text("Suffix, added to every premise") },
                maxLines = 3,
            )
            val note = when {
                status.isNotBlank() -> status
                !authorized -> "Sign in on the page and confirm in the orb before anything can be sent."
                else -> ""
            }
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Horizontally scrollable saved chips. Holding any chip enables management; the close buttons
 * only remove saved entries. Dragging in that mode moves the keyed item across neighboring
 * midpoints, including across the scrollable viewport. Order changes are persisted by the host.
 */
@Composable
private fun ChunkStrip(
    chunks: List<String>,
    suffix: String,
    managing: Boolean,
    adding: Boolean,
    onManage: () -> Unit,
    onToggle: (String) -> Unit,
    onRemove: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    val move by rememberUpdatedState(onMove)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val edge = with(LocalDensity.current) { 32.dp.toPx() }
    var dragged by remember { mutableStateOf<String?>(null) }
    var center by remember { mutableStateOf(0f) }
    fun moveAcrossNeighbors() {
        val key = dragged ?: return
        val items = list.layoutInfo.visibleItemsInfo
        val current = items.firstOrNull { it.key == key } ?: return
        val target = items.firstOrNull {
            it.index < current.index && center < it.offset + it.size / 2f
        } ?: items.lastOrNull {
            it.index > current.index && center > it.offset + it.size / 2f
        }
        if (target != null) move(key, target.index)
    }
    LaunchedEffect(dragged, managing) {
        if (!managing) { dragged = null; return@LaunchedEffect }
        while (dragged != null) {
            withFrameNanos { }
            val layout = list.layoutInfo
            val delta = when {
                center < layout.viewportStartOffset + edge -> -edge / 4
                center > layout.viewportEndOffset - edge -> edge / 4
                else -> 0f
            }
            if (delta != 0f) {
                list.scrollBy(delta)
                moveAcrossNeighbors()
            }
        }
    }
    BoxWithConstraints(modifier) {
        val chipWidth = maxWidth
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            state = list,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            userScrollEnabled = dragged == null,
        ) {
            items(chunks, key = { it }) { chunk ->
                val dragModifier = if (managing) Modifier.pointerInput(chunk, rtl) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == chunk }
                            if (item != null) { center = item.offset + item.size / 2f; dragged = chunk }
                        },
                        onHorizontalDrag = { change, amount ->
                            if (dragged == chunk) {
                                change.consume()
                                center += if (rtl) -amount else amount
                                moveAcrossNeighbors()
                            }
                        },
                        onDragEnd = { dragged = null },
                        onDragCancel = { dragged = null },
                    )
                } else Modifier
                Row(
                    modifier = Modifier.zIndex(if (dragged == chunk) 1f else 0f)
                        .graphicsLayer {
                            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == chunk }
                            if (dragged == chunk && item != null) {
                                val delta = center - item.offset - item.size / 2f
                                translationX = if (rtl) -delta else delta
                            } else translationX = 0f
                        }.then(dragModifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ConveyChip(
                        label = { Text(chunk, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = SuffixChunks.included(suffix, chunk),
                        onClick = if (!managing && !adding) ({ onToggle(chunk) }) else null,
                        onRemove = if (managing) ({ onRemove(chunk) }) else null,
                        removeLabel = "Delete chunk: $chunk",
                        modifier = Modifier.widthIn(max = chipWidth).then(
                            if (!managing && !adding) Modifier.conveyLongPress(onLongPress = onManage) else Modifier
                        ),
                    )
                }
            }
        }
    }
}
