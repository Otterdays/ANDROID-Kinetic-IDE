package com.tabletaide.ide.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tabletaide.ide.ui.theme.KineticColors
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first

/** Above this, colouring on every keystroke costs more than it gives. */
private const val HighlightCharLimit = 50_000

@Composable
fun CodeEditorPane(
    tab: EditorTab?,
    prefs: EditorPrefs,
    findVisible: Boolean,
    onFindVisibleChange: (Boolean) -> Unit,
    onEdit: (path: String, text: String, selectionStart: Int, selectionEnd: Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onScrollPxCommitted: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tab == null) {
        EditorEmptyState(modifier)
        return
    }
    // One instance per file, so scroll, find and IME state never leak between tabs.
    key(tab.path) {
        OpenFileEditor(tab, prefs, findVisible, onFindVisibleChange, onEdit, onUndo, onRedo, onScrollPxCommitted, modifier)
    }
}

@OptIn(ExperimentalLayoutApi::class, FlowPreview::class)
@Composable
private fun OpenFileEditor(
    tab: EditorTab,
    prefs: EditorPrefs,
    findVisible: Boolean,
    onFindVisibleChange: (Boolean) -> Unit,
    onEdit: (path: String, text: String, selectionStart: Int, selectionEnd: Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onScrollPxCommitted: (String, Int) -> Unit,
    modifier: Modifier,
) {
    // The field owns its value while typing. Rebuilding it from the view model on each keystroke
    // drops the keyboard's composing region, which breaks autocorrect and swipe input.
    var field by remember(tab.revision) {
        mutableStateOf(
            TextFieldValue(
                tab.content,
                TextRange(
                    tab.selectionStart.coerceIn(0, tab.content.length),
                    tab.selectionEnd.coerceIn(0, tab.content.length),
                ),
            ),
        )
    }
    val text = field.text
    val vertical = remember { ScrollState(tab.scrollPx) }
    val horizontal = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var viewportPx by remember { mutableIntStateOf(0) }
    var editorFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        snapshotFlow { vertical.value }.debounce(300).collect { onScrollPxCommitted(tab.path, it) }
    }

    fun push(value: TextFieldValue) {
        field = value
        onEdit(tab.path, value.text, value.selection.start, value.selection.end)
    }

    fun onTyped(value: TextFieldValue) {
        val indented = if (value.selection.collapsed) {
            autoIndent(field.text, value.text, value.selection.start)
        } else {
            null
        }
        push(indented?.let { TextFieldValue(it.text, TextRange(it.cursor)) } ?: value)
    }

    fun insert(snippet: String) {
        val selection = field.selection
        push(
            TextFieldValue(
                field.text.replaceRange(selection.min, selection.max, snippet),
                TextRange(selection.min + snippet.length),
            ),
        )
    }

    fun onTabKey(outdent: Boolean) {
        val selection = field.selection
        if (!outdent && '\n' !in field.text.substring(selection.min, selection.max)) return insert(INDENT)
        val edit = shiftLines(field.text, selection.min, selection.max, outdent)
        push(TextFieldValue(edit.text, TextRange(edit.start, edit.end)))
    }

    suspend fun reveal(offset: Int) {
        val result = layout ?: return
        val line = result.getLineForOffset(offset.coerceIn(0, result.layoutInput.text.length))
        val top = result.getLineTop(line).toInt()
        if (top < vertical.value || top > vertical.value + viewportPx * 3 / 4) {
            vertical.animateScrollTo((top - viewportPx / 3).coerceAtLeast(0))
        }
    }

    // Undo, reload and "go to line" move the caret from outside; bring it into view.
    LaunchedEffect(tab.revision) {
        if (tab.revision > 0) {
            snapshotFlow { layout }.first { it?.layoutInput?.text?.length == field.text.length }
            reveal(field.selection.start)
        }
    }

    var query by remember { mutableStateOf("") }
    val matches = remember(text, query, findVisible) {
        if (findVisible) findMatches(text, query) else emptyList()
    }

    val palette = KineticColors.palette
    val language = remember(tab.path) { SyntaxLanguages.forPath(tab.path) }
    val highlighted = remember(text, language, palette, matches) {
        buildHighlighted(text, language, matches, query.length)
    }
    val transformation = remember(highlighted) {
        VisualTransformation { source ->
            // Never return text that differs from the field's own; offsets must match exactly.
            val shown = if (source.text == highlighted.text) highlighted else source
            TransformedText(shown, OffsetMapping.Identity)
        }
    }

    val lineHeight = (prefs.fontSizeSp * 1.45f).sp
    val style = TextStyle(
        color = palette.onSurface,
        fontSize = prefs.fontSizeSp.sp,
        lineHeight = lineHeight,
        fontFamily = FontFamily.Monospace,
        // Default trimming makes the first line shorter than the rest.
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    val starts = remember(text) { lineStarts(text) }
    val density = LocalDensity.current
    val gutterWidth = with(density) {
        (prefs.fontSizeSp * 0.62f * starts.size.toString().length.coerceAtLeast(3)).sp.toDp() + 20.dp
    }
    val measurer = rememberTextMeasurer(cacheSize = 256)

    Column(modifier.fillMaxSize().background(palette.surface)) {
        if (findVisible) {
            FindBar(
                query = query,
                onQueryChange = { query = it },
                matches = matches,
                caret = field.selection.min,
                onJump = { offset ->
                    push(field.copy(selection = TextRange(offset, offset + query.length)))
                },
                revealKey = field.selection,
                onReveal = { reveal(it) },
                onReplace = { replacement ->
                    val at = field.selection.min
                    if (at in matches) {
                        push(
                            TextFieldValue(
                                text.replaceRange(at, at + query.length, replacement),
                                TextRange(at + replacement.length),
                            ),
                        )
                    }
                },
                onReplaceAll = { replacement ->
                    push(TextFieldValue(text.replace(query, replacement, ignoreCase = true), TextRange(0)))
                },
                onClose = { onFindVisibleChange(false) },
            )
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            viewportPx = constraints.maxHeight
            val viewportHeight = maxHeight
            val textWidth = maxWidth - gutterWidth
            Row(Modifier.fillMaxSize().verticalScroll(vertical)) {
                Spacer(
                    Modifier
                        .width(gutterWidth)
                        .height(
                            with(density) { (layout?.size?.height ?: 0).toDp() }
                                .coerceAtLeast(viewportHeight),
                        )
                        .background(palette.surfaceContainerLow)
                        .drawBehind {
                            // Numbers come from the real layout, so they stay aligned when lines
                            // wrap, and only the visible ones are drawn.
                            val result = layout ?: return@drawBehind
                            val length = result.layoutInput.text.length
                            val top = vertical.value.toFloat()
                            val firstVisual = result.getLineForVerticalPosition(top)
                            val firstOffset = result.getLineStart(firstVisual)
                            var index = starts.binarySearch(firstOffset).let { if (it >= 0) it else -it - 2 }
                                .coerceAtLeast(0)
                            val caretLine = starts.binarySearch(field.selection.start)
                                .let { if (it >= 0) it else -it - 2 }
                            while (index < starts.size && starts[index] <= length) {
                                val y = result.getLineTop(result.getLineForOffset(starts[index]))
                                if (y > top + viewportPx) break
                                val label = measurer.measure(
                                    (index + 1).toString(),
                                    style.copy(
                                        color = if (index == caretLine) palette.primary else palette.outline,
                                    ),
                                )
                                drawText(label, topLeft = Offset(size.width - label.size.width - 10.dp.toPx(), y))
                                index++
                            }
                        },
                )
                BasicTextField(
                    value = field,
                    onValueChange = ::onTyped,
                    textStyle = style,
                    cursorBrush = SolidColor(palette.primary),
                    visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    onTextLayout = { layout = it },
                    modifier = Modifier
                        .onFocusChanged { editorFocused = it.isFocused }
                        .onPreviewKeyEvent { event ->
                            val down = event.type == KeyEventType.KeyDown
                            when {
                                event.key == Key.Tab && !event.isCtrlPressed -> {
                                    if (down) onTabKey(event.isShiftPressed)
                                    true
                                }
                                !event.isCtrlPressed -> false
                                // The field's own undo knows nothing about our history.
                                event.key == Key.Z -> {
                                    if (down) if (event.isShiftPressed) onRedo() else onUndo()
                                    true
                                }
                                event.key == Key.Y -> {
                                    if (down) onRedo()
                                    true
                                }
                                else -> false
                            }
                        }
                        .then(if (prefs.wordWrap) Modifier.width(textWidth) else Modifier.horizontalScroll(horizontal))
                        .widthIn(min = textWidth)
                        .heightIn(min = viewportHeight)
                        .drawBehind {
                            val result = layout ?: return@drawBehind
                            val caret = field.selection.start.coerceAtMost(result.layoutInput.text.length)
                            val line = result.getLineForOffset(caret)
                            drawRect(
                                palette.onSurface.copy(alpha = 0.05f),
                                Offset(0f, result.getLineTop(line)),
                                Size(size.width, result.getLineBottom(line) - result.getLineTop(line)),
                            )
                        }
                        .padding(start = 10.dp, end = 16.dp),
                )
            }
        }
        if (editorFocused && WindowInsets.isImeVisible) SymbolBar(::insert)
    }
}

private fun buildHighlighted(
    text: String,
    language: SyntaxLanguage?,
    matches: List<Int>,
    matchLength: Int,
): AnnotatedString {
    val spans = ArrayList<AnnotatedString.Range<SpanStyle>>()
    if (language != null && text.length <= HighlightCharLimit) {
        val palette = KineticColors.palette
        val styles = mapOf(
            TokenKind.Keyword to SpanStyle(palette.secondary),
            TokenKind.Type to SpanStyle(palette.primary),
            TokenKind.Text to SpanStyle(palette.tertiary),
            TokenKind.Number to SpanStyle(palette.railAccent),
            TokenKind.Comment to SpanStyle(palette.outline),
            TokenKind.Tag to SpanStyle(palette.primary),
        )
        tokenize(text, language).forEach { token ->
            spans += AnnotatedString.Range(styles.getValue(token.kind), token.start, token.end)
        }
    }
    val matchStyle = SpanStyle(background = KineticColors.secondary.copy(alpha = 0.3f))
    matches.forEach { spans += AnnotatedString.Range(matchStyle, it, it + matchLength) }
    return AnnotatedString(text, spans)
}

@Composable
private fun EditorEmptyState(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().background(KineticColors.surface).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No file open", color = KineticColors.onSurface, style = MaterialTheme.typography.titleMedium)
        Text(
            "Pick a file in the explorer, or press Ctrl+P for commands.",
            color = KineticColors.onSurfaceVariant,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Characters that take several taps on a touch keyboard. */
@Composable
private fun SymbolBar(onInsert: (String) -> Unit) {
    val symbols = listOf("{", "}", "(", ")", "[", "]", "<", ">", "=", "\"", "'", ";", ":", "/", "\\", "|", "&", "!", "$", "#", "_", "-", "+", "*")
    Row(
        Modifier
            .fillMaxWidth()
            .background(KineticColors.surfaceContainerHigh)
            .horizontalScroll(rememberScrollState()),
    ) {
        SymbolKey("Tab") { onInsert(INDENT) }
        symbols.forEach { symbol -> SymbolKey(symbol) { onInsert(symbol) } }
    }
}

@Composable
private fun SymbolKey(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clickable(onClick = onClick).heightIn(min = 44.dp).widthIn(min = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = KineticColors.onSurface, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
    }
}

@Composable
private fun FindBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matches: List<Int>,
    caret: Int,
    onJump: (Int) -> Unit,
    revealKey: TextRange,
    onReveal: suspend (Int) -> Unit,
    onReplace: (String) -> Unit,
    onReplaceAll: (String) -> Unit,
    onClose: () -> Unit,
) {
    var replacement by remember { mutableStateOf("") }
    val queryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { queryFocus.requestFocus() }
    LaunchedEffect(revealKey) { if (caret in matches) onReveal(caret) }

    fun next() = (matches.firstOrNull { it > caret } ?: matches.firstOrNull())?.let(onJump)
    fun previous() = (matches.lastOrNull { it < caret } ?: matches.lastOrNull())?.let(onJump)

    val current = matches.indexOf(caret)
    Column(Modifier.fillMaxWidth().background(KineticColors.surfaceContainerHigh).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FindInput(
                query, onQueryChange, "Find",
                Modifier.weight(1f).focusRequester(queryFocus).onPreviewKeyEvent { event ->
                    when {
                        event.type != KeyEventType.KeyDown -> false
                        event.key == Key.Enter -> { next(); true }
                        event.key == Key.Escape -> { onClose(); true }
                        else -> false
                    }
                },
            )
            Text(
                when {
                    query.isEmpty() -> ""
                    matches.isEmpty() -> "No results"
                    current >= 0 -> "${current + 1}/${matches.size}"
                    else -> "${matches.size} found"
                },
                color = KineticColors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            IconButton(onClick = { previous() }, enabled = matches.isNotEmpty()) {
                Icon(Icons.Default.KeyboardArrowUp, "Previous match")
            }
            IconButton(onClick = { next() }, enabled = matches.isNotEmpty()) {
                Icon(Icons.Default.KeyboardArrowDown, "Next match")
            }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close find") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FindInput(replacement, { replacement = it }, "Replace with", Modifier.weight(1f))
            TextButton(onClick = { onReplace(replacement) }, enabled = current >= 0) { Text("Replace") }
            TextButton(onClick = { onReplaceAll(replacement) }, enabled = matches.isNotEmpty()) { Text("All") }
        }
    }
}

@Composable
internal fun FindInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        textStyle = TextStyle(
            color = KineticColors.onSurface,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
        ),
        cursorBrush = SolidColor(KineticColors.primary),
        modifier = modifier,
        decorationBox = { inner ->
            Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, color = KineticColors.outline, fontSize = 14.sp)
                inner()
            }
        },
    )
}
