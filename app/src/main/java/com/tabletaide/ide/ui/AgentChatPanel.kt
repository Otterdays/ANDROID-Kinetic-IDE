package com.tabletaide.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tabletaide.ide.data.LlmCredentialState
import com.tabletaide.ide.data.LlmProvider
import com.tabletaide.ide.data.LlmSelectionState
import com.tabletaide.ide.data.ModelPickerUiState
import com.tabletaide.ide.data.TelemetrySummary
import com.tabletaide.ide.ui.theme.KineticColors
import java.util.Locale

@Composable
fun AgentChatPanel(
    lines: List<AgentViewModel.ChatLine>,
    busy: Boolean,
    enhancingPrompt: Boolean,
    error: String?,
    selection: LlmSelectionState,
    credentials: LlmCredentialState,
    modelPickerState: ModelPickerUiState,
    telemetrySummary: TelemetrySummary,
    composerDraft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onEnhancePrompt: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
    onModelSelect: (LlmProvider, String) -> Unit,
    onLoadModels: () -> Unit,
    onOpenApiKeys: () -> Unit,
    /** Workspace-relative revert for captured write/edit tool rows ([TRACE: DOCS/ROADMAP.md] Epic 2.2). */
    onRevertToolMutation: (String) -> Unit,
    onApplyToolMutation: (String) -> Unit,
    /** Restore workspace state from before a `run_command` execution. */
    onRevertCommandMutation: (String) -> Unit,
    onReapplyCommandMutation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var modelPickerVisible by remember { mutableStateOf(false) }
    val hasKey = credentials.hasKey(selection.provider)
    val ready = !busy && !enhancingPrompt && composerDraft.isNotBlank()
    Column(modifier.fillMaxHeight().fillMaxWidth().background(KineticColors.surfaceContainerHigh)) {
        ModelPickerDialog(
            visible = modelPickerVisible,
            currentProvider = selection.provider,
            currentModelId = selection.modelId,
            credentials = credentials,
            pickerState = modelPickerState,
            onDismiss = { modelPickerVisible = false },
            onSelect = onModelSelect,
            onLoadModels = onLoadModels,
            onOpenApiKeys = {
                modelPickerVisible = false
                onOpenApiKeys()
            },
        )
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { if (hasKey) modelPickerVisible = true else onOpenApiKeys() },
                enabled = !busy,
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Text(
                    when {
                        !hasKey -> "Add API key"
                        !selection.hasModel -> "Choose a model"
                        else -> selection.label
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = "Change model")
            }
            Spacer(Modifier.weight(0.01f))
            IconButton(onClick = onOpenApiKeys, enabled = !busy) { Icon(Icons.Default.Key, "API keys") }
            IconButton(onClick = onClear, enabled = !busy && lines.isNotEmpty()) {
                Icon(Icons.Default.DeleteSweep, "Clear chat")
            }
        }
        if (busy || enhancingPrompt) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        } else {
            HorizontalDivider(thickness = 2.dp, color = KineticColors.outlineVariant.copy(alpha = 0.3f))
        }
        ChatLines(
            lines = lines,
            modifier = Modifier.weight(1f),
            emptyText = if (hasKey) {
                "Ask for a change, a fix, or an explanation. The agent can read, edit and search files in this workspace."
            } else {
                "Add an API key for Claude, Gemini, OpenAI, Grok or OpenRouter to start."
            },
        ) { line ->
            ToolCard(
                line,
                busy,
                onRevertToolMutation,
                onApplyToolMutation,
                onRevertCommandMutation,
                onReapplyCommandMutation,
            )
        }
        error?.let {
            SelectionContainer {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
            TextField(
                value = composerDraft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        val submit = event.key == Key.Enter && event.isCtrlPressed
                        if (submit && event.type == KeyEventType.KeyDown && ready) onSend()
                        submit
                    },
                enabled = !enhancingPrompt,
                minLines = 2,
                maxLines = 6,
                placeholder = { Text("Message the agent", color = KineticColors.outline, fontSize = 14.sp) },
                textStyle = TextStyle(fontSize = 14.sp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = KineticColors.surfaceBright,
                    unfocusedContainerColor = KineticColors.surfaceBright,
                    disabledContainerColor = KineticColors.surfaceBright.copy(alpha = 0.5f),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    cursorColor = KineticColors.primary,
                    focusedTextColor = KineticColors.onSurface,
                    unfocusedTextColor = KineticColors.onSurface,
                ),
                shape = RoundedCornerShape(12.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { if (hasKey) onEnhancePrompt() else onOpenApiKeys() },
                    enabled = ready,
                ) {
                    Text(if (enhancingPrompt) "Enhancing…" else "Enhance prompt", fontSize = 12.sp)
                }
                Text(
                    text = if (telemetrySummary.turnCount > 0) {
                        "~${telemetrySummary.totalTokens} tokens, ${formatUsd(telemetrySummary.estimatedCostUsd)}"
                    } else {
                        ""
                    },
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    color = KineticColors.outline,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                if (busy) {
                    FilledIconButton(
                        onClick = onStop,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = KineticColors.error),
                    ) { Icon(Icons.Default.Stop, "Stop the agent") }
                } else {
                    FilledIconButton(
                        onClick = {
                            when {
                                !hasKey -> onOpenApiKeys()
                                !selection.hasModel -> modelPickerVisible = true
                                else -> onSend()
                            }
                        },
                        enabled = ready,
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                }
            }
        }
    }
}

@Composable
private fun ChatLines(
    lines: List<AgentViewModel.ChatLine>,
    emptyText: String,
    modifier: Modifier = Modifier,
    toolCard: @Composable (AgentViewModel.ChatLine.Tool) -> Unit,
) {
    if (lines.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                emptyText,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                color = KineticColors.onSurfaceVariant,
            )
        }
        return
    }
    val state = rememberLazyListState()
    // Follow new output until the user scrolls up, and resume once they return to the end.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        snapshotFlow {
            when {
                state.isScrollInProgress && state.lastScrolledBackward -> false
                !state.canScrollForward -> true
                else -> null
            }
        }.collect { if (it != null) follow = it }
    }
    LaunchedEffect(lines) {
        if (lines.last() is AgentViewModel.ChatLine.User) follow = true
        if (follow) state.scrollToItem(lines.lastIndex, Int.MAX_VALUE)
    }
    LazyColumn(
        state = state,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(lines, key = { it.id }) { line ->
            when (line) {
                is AgentViewModel.ChatLine.User -> SelectionContainer {
                    Text(
                        text = line.text,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = KineticColors.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(KineticColors.primary.copy(alpha = 0.14f))
                            .padding(12.dp),
                    )
                }
                is AgentViewModel.ChatLine.AssistantStreaming -> AssistantReply(line.text.ifEmpty { "…" })
                is AgentViewModel.ChatLine.AssistantDone -> AssistantReply(line.text)
                is AgentViewModel.ChatLine.Tool -> toolCard(line)
            }
        }
    }
}

@Composable
private fun AssistantReply(text: String) {
    val segments = remember(text) { splitCodeFences(text) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        segments.forEach { segment ->
            if (segment.isCode) {
                CodeBlock(segment.text)
            } else {
                SelectionContainer {
                    Text(segment.text, fontSize = 14.sp, lineHeight = 21.sp, color = KineticColors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(code: String) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(KineticColors.surfaceContainerLowest),
    ) {
        TextButton(
            onClick = { clipboard.setText(AnnotatedString(code)) },
            modifier = Modifier.align(Alignment.End),
        ) { Text("Copy", fontSize = 12.sp) }
        SelectionContainer {
            Text(
                code,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = KineticColors.onSurface,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun ToolCard(
    line: AgentViewModel.ChatLine.Tool,
    busy: Boolean,
    onRevertToolMutation: (String) -> Unit,
    onApplyToolMutation: (String) -> Unit,
    onRevertCommandMutation: (String) -> Unit,
    onReapplyCommandMutation: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var expanded by remember(line.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(KineticColors.primary.copy(alpha = 0.08f))
            .border(
                1.dp,
                KineticColors.primary.copy(alpha = 0.25f),
                RoundedCornerShape(12.dp),
            )
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${line.name} · ${line.receipt.target}",
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Bold,
                color = if (line.receipt.status == "OK") {
                    KineticColors.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Text(
                if (expanded) "▼" else "▶",
                fontSize = 11.sp,
                color = KineticColors.outline,
            )
        }
        Text(
            text = if (expanded) line.resultFull else line.preview,
            fontSize = 12.sp,
            color = KineticColors.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 6.dp)
                .clickable { expanded = true },
        )
        if (expanded) {
            ToolReceiptView(line.receipt)
            val cmd = line.commandMutation
            if (cmd != null && line.receipt.status == "OK") {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        "WORKSPACE CHANGES · ${cmd.diff.summary()}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = KineticColors.outline,
                    )
                    val changedPreview = (cmd.diff.added.map { "+ $it" } +
                        cmd.diff.modified.map { "~ $it" } +
                        cmd.diff.deleted.map { "- $it" }).take(8)
                    changedPreview.forEach { lineText ->
                        Text(
                            lineText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = KineticColors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    val total = cmd.diff.added.size + cmd.diff.modified.size + cmd.diff.deleted.size
                    if (total > changedPreview.size) {
                        Text(
                            "… +${total - changedPreview.size} more",
                            fontSize = 11.sp,
                            color = KineticColors.outline,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    when (cmd.phase) {
                        AgentViewModel.CommandMutationPhase.APPLIED_ON_DISK -> {
                            TextButton(
                                onClick = { onRevertCommandMutation(line.id) },
                                enabled = !busy,
                            ) {
                                Text("Revert command changes", fontSize = 12.sp)
                            }
                        }
                        AgentViewModel.CommandMutationPhase.REVERTED -> {
                            TextButton(
                                onClick = { onReapplyCommandMutation(line.id) },
                                enabled = !busy,
                            ) {
                                Text("Reapply command changes", fontSize = 12.sp)
                            }
                        }
                        AgentViewModel.CommandMutationPhase.CONFLICT -> {
                            Text(
                                "Conflicts blocked some restores. Manual review needed.",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                    cmd.conflicts.take(4).forEach { c ->
                        Text(
                            "• ${c.path}: ${c.reason}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            val mut = line.mutation
            if (mut != null && line.receipt.status == "OK") {
                when (mut.phase) {
                    AgentViewModel.ToolMutationPhase.APPLIED_ON_DISK -> {
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                onClick = { onRevertToolMutation(line.id) },
                                enabled = !busy,
                            ) {
                                Text("Revert file", fontSize = 12.sp)
                            }
                        }
                    }
                    AgentViewModel.ToolMutationPhase.REVERTED -> {
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                onClick = { onApplyToolMutation(line.id) },
                                enabled = !busy,
                            ) {
                                Text("Apply again", fontSize = 12.sp)
                            }
                        }
                    }
                    AgentViewModel.ToolMutationPhase.CONFLICT -> {
                        Text(
                            mut.conflictDetail ?: "Conflict",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Request (JSON)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = KineticColors.outline,
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(line.inputJson))
                    },
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(
                        "Copy JSON",
                        fontSize = 11.sp,
                        color = KineticColors.primary,
                    )
                }
            }
            Text(
                line.inputJson,
                fontSize = 11.sp,
                color = KineticColors.onSurfaceVariant,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ToolReceiptView(receipt: AgentViewModel.ToolReceipt) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(KineticColors.surfaceContainerHighest.copy(alpha = 0.45f))
            .border(1.dp, KineticColors.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        Text(
            "Details",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = KineticColors.outline,
        )
        Text(
            "${receipt.startedAt} · ${receipt.durationMs}ms · ${receipt.providerName}",
            fontSize = 11.sp,
            color = KineticColors.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            "${receipt.toolName} → ${receipt.target}",
            fontSize = 12.sp,
            color = KineticColors.onSurface,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            "Risk: ${receipt.riskClass} · Policy: ${receipt.policyMode} · Decision: ${receipt.approvalOutcome}",
            fontSize = 11.sp,
            color = KineticColors.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private fun formatUsd(value: Double): String =
    "$" + String.format(Locale.US, "%.4f", value)
