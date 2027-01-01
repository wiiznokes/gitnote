package io.github.wiiznokes.gitnote.ui.screen.app.edit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val textPadding = 16.dp

// Empty space after the last line, so that the save button never covers the end of the note:
// button size (56) + button margin (16) + gap (8)
private val saveButtonSpace = 80.dp

/**
 * By default, the text field scrolls to its cursor as soon as it gets the focus. This happens
 * before the cursor is moved to the position of the tap, so it scrolls to the previous cursor
 * (the top of the note when it was just opened). [FollowCursor] is used instead.
 */
@OptIn(ExperimentalFoundationApi::class)
private object NoAutoScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    readOnly: Boolean,
    keyboardActions: KeyboardActions,
) {
    val scrollState = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var isFocused by remember { mutableStateOf(false) }

    val bottomSpace = if (readOnly) textPadding else saveButtonSpace

    FollowCursor(
        value = value,
        layout = layout,
        isFocused = isFocused,
        scrollState = scrollState,
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight

        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
            ) {
                BasicTextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused },
                    value = value,
                    onValueChange = onValueChange,
                    readOnly = readOnly,
                    textStyle = LocalTextStyle.current.copy(
                        color = MaterialTheme.colorScheme.onBackground
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardActions = keyboardActions,
                    onTextLayout = { layout = it },
                    decorationBox = { innerTextField ->
                        // the padding is inside the text field, to keep it clickable
                        Box(
                            modifier = Modifier.padding(
                                start = textPadding,
                                top = textPadding,
                                end = textPadding,
                                bottom = bottomSpace
                            )
                        ) {
                            innerTextField()
                        }
                    }
                )
            }
        }
    }
}

private data class CursorState(
    val value: TextFieldValue,
    val layout: TextLayoutResult,
    val viewportHeight: Int,
    val isFocused: Boolean,
)

/**
 * Keep the cursor visible when it moves, when the text changes,
 * and when the keyboard reduces the visible part of the note.
 */
@Composable
private fun FollowCursor(
    value: TextFieldValue,
    layout: TextLayoutResult?,
    isFocused: Boolean,
    scrollState: ScrollState,
) {
    val currentValue by rememberUpdatedState(value)
    val currentLayout by rememberUpdatedState(layout)
    val currentIsFocused by rememberUpdatedState(isFocused)
    val density = LocalDensity.current

    LaunchedEffect(scrollState, density) {
        val topPadding = with(density) { textPadding.toPx() }
        val saveButtonMargin = with(density) { saveButtonSpace.toPx() }

        var previous: CursorState? = null

        snapshotFlow {
            currentLayout?.let {
                CursorState(currentValue, it, scrollState.viewportSize, currentIsFocused)
            }
        }.collect { state ->
            // the layout is computed after the value: wait for the matching one
            if (state == null || state.layout.layoutInput.text.text != state.value.text) {
                return@collect
            }

            val old = previous
            previous = state
            if (old == null) return@collect

            val selection = state.value.selection
            val oldSelection = old.value.selection

            val textChanged = old.value.text != state.value.text
            val selectionChanged = oldSelection != selection
            val viewportReduced = state.isFocused && state.viewportHeight < old.viewportHeight

            if (!textChanged && !selectionChanged && !viewportReduced) return@collect

            // follow the handle which is being moved
            val offset = if (selection.end == oldSelection.end) selection.start else selection.end
            val cursor = state.layout.getCursorRect(offset)
            val top = cursor.top + topPadding
            val bottom = cursor.bottom + topPadding

            val scroll = scrollState.value

            if (!textChanged && !selectionChanged) {
                // don't come back to the cursor if the user scrolled away from it
                val wasVisible = bottom > scroll && top < scroll + old.viewportHeight
                if (!wasVisible) return@collect
            }

            // A simple tap must not move the text if the cursor is already visible, otherwise
            // a double tap would select the wrong word.
            val bottomMargin = if (textChanged || viewportReduced) {
                saveButtonMargin.coerceAtMost(state.viewportHeight / 2f)
            } else 0f

            val target = when {
                top < scroll -> top
                bottom + bottomMargin > scroll + state.viewportHeight ->
                    bottom + bottomMargin - state.viewportHeight

                else -> return@collect
            }

            // in its own coroutine, because it is cancelled if the user is scrolling
            launch { scrollState.scrollTo(target.roundToInt()) }
        }
    }
}
