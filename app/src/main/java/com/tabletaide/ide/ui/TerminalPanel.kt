package com.tabletaide.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tabletaide.ide.data.CommandRunnerUiState
import com.tabletaide.ide.ui.theme.KineticColors

private enum class TerminalTab { Terminal, Output, Debug }

@Composable
fun TerminalPanel(
    runnerState: CommandRunnerUiState,
    onRunCommand: (String) -> Boolean,
    onCancel: () -> Unit,
    onClear: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    /** Null when the panel fills the screen and has nothing to collapse into. */
    onCollapse: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableStateOf(TerminalTab.Terminal) }
    var draft by remember { mutableStateOf("") }
    val history = remember { mutableListOf<String>() }
    var historyIndex by remember { mutableIntStateOf(0) }

    fun submit() {
        val command = draft.trim()
        if (command.isEmpty() || runnerState.busy || !onRunCommand(command)) return
        if (history.lastOrNull() != command) history += command
        historyIndex = history.size
        draft = ""
        tab = TerminalTab.Terminal
    }

    fun recall(step: Int) {
        historyIndex = (historyIndex + step).coerceIn(0, history.size)
        draft = history.getOrElse(historyIndex) { "" }
    }

    Column(modifier.fillMaxWidth().background(KineticColors.surfaceContainerLowest)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(KineticColors.surfaceContainerHigh)
                .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TerminalTab.entries.forEach { entry ->
                Text(
                    text = entry.name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry == tab) KineticColors.primary else KineticColors.onSurfaceVariant,
                    modifier = Modifier
                        .clickable { tab = entry }
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClear, enabled = runnerState.available) { Text("Clear", fontSize = 12.sp) }
            onCollapse?.let {
                IconButton(onClick = it) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Hide terminal",
                        tint = KineticColors.onSurfaceVariant,
                    )
                }
            }
        }
        val text = when (tab) {
            TerminalTab.Terminal -> runnerState.terminalText
            TerminalTab.Output -> runnerState.outputText
            TerminalTab.Debug -> runnerState.debugText
        }.ifBlank { runnerState.availabilityMessage ?: "No output yet." }
        val scroll = rememberScrollState()
        // maxValue changes once the new text has been laid out, so this lands on the real end.
        LaunchedEffect(scroll.maxValue, tab) { scroll.scrollTo(scroll.maxValue) }
        // SelectionContainer ignores the weight itself, which pushed the input off the panel.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            SelectionContainer {
                Column(Modifier.verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(
                        text = text,
                        color = KineticColors.onSurface,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    runnerState.errorMessage?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
        if (runnerState.available) {
            Row(
                Modifier.fillMaxWidth().background(KineticColors.surfaceContainerHigh).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$", color = KineticColors.primary, fontFamily = FontFamily.Monospace)
                FindInput(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = if (runnerState.busy) "Running ${runnerState.currentCommand}" else "Type a command",
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.Enter -> { submit(); true }
                                Key.DirectionUp -> { recall(-1); true }
                                Key.DirectionDown -> { recall(1); true }
                                else -> false
                            }
                        },
                )
                if (runnerState.busy) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Stop, "Stop command", tint = MaterialTheme.colorScheme.error)
                    }
                } else {
                    IconButton(onClick = ::submit, enabled = draft.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardReturn, "Run command")
                    }
                }
            }
        }
    }
}
