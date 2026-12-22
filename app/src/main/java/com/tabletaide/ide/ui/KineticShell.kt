package com.tabletaide.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Commit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tabletaide.ide.data.GitRepoUiState
import com.tabletaide.ide.ui.theme.KineticColors

/** What the bottom bar switches between when there is no room for panes side by side. */
enum class CompactPane(val label: String, val icon: ImageVector) {
    Files("Files", Icons.Default.Inventory2),
    Search("Search", Icons.Default.Search),
    Editor("Editor", Icons.Default.Code),
    Terminal("Terminal", Icons.Default.Terminal),
    Agent("Agent", Icons.Default.SmartToy),
}

@Composable
fun KineticBottomBar(
    selected: CompactPane,
    onSelect: (CompactPane) -> Unit,
) {
    NavigationBar(
        containerColor = KineticColors.surfaceContainerHigh,
        windowInsets = WindowInsets(0),
        modifier = Modifier.height(64.dp),
    ) {
        CompactPane.entries.forEach { pane ->
            NavigationBarItem(
                selected = pane == selected,
                onClick = { onSelect(pane) },
                icon = { Icon(pane.icon, contentDescription = null) },
                label = { Text(pane.label, fontSize = 11.sp, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = KineticColors.railAccent,
                    selectedTextColor = KineticColors.railAccent,
                    indicatorColor = KineticColors.railAccent.copy(alpha = 0.18f),
                    unselectedIconColor = KineticColors.onSurfaceVariant,
                    unselectedTextColor = KineticColors.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
fun KineticNavRail(
    /** Null when the side pane is closed. */
    openSection: RailSection?,
    terminalVisible: Boolean,
    agentVisible: Boolean,
    onSection: (RailSection) -> Unit,
    onToggleTerminal: () -> Unit,
    onToggleAgent: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationRail(
        modifier = modifier.width(80.dp).fillMaxHeight(),
        containerColor = KineticColors.surfaceContainerHigh,
        windowInsets = WindowInsets(0),
    ) {
        Column(
            Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RailButton("Explorer", Icons.Default.Inventory2, openSection == RailSection.Explorer) {
                onSection(RailSection.Explorer)
            }
            RailButton("Search", Icons.Default.Search, openSection == RailSection.Search) {
                onSection(RailSection.Search)
            }
            RailButton("Terminal", Icons.Default.Terminal, terminalVisible, onToggleTerminal)
            RailButton("Agent", Icons.Default.SmartToy, agentVisible, onToggleAgent)
            RailButton("Settings", Icons.Default.Settings, false, onOpenSettings)
        }
    }
}

@Composable
private fun RailButton(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    NavigationRailItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = null) },
        label = { Text(label, fontSize = 11.sp, maxLines = 1) },
        colors = NavigationRailItemDefaults.colors(
            selectedIconColor = KineticColors.railAccent,
            selectedTextColor = KineticColors.railAccent,
            indicatorColor = KineticColors.railAccent.copy(alpha = 0.18f),
            unselectedIconColor = KineticColors.onSurfaceVariant,
            unselectedTextColor = KineticColors.onSurfaceVariant,
        ),
    )
}

@Composable
fun KineticTopBar(
    tabs: List<EditorTab>,
    selectedIndex: Int,
    compact: Boolean,
    canUndoNow: Boolean,
    canRedoNow: Boolean,
    gitState: GitRepoUiState,
    runnerAvailable: Boolean,
    runnerBusy: Boolean,
    onSelectTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenCommitDialog: () -> Unit,
    onExecute: () -> Unit,
    onOpenPalette: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions: @Composable () -> Unit = {
        if (gitState.available) {
            TextButton(onClick = onOpenCommitDialog) {
                Icon(Icons.Default.Commit, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    buildString {
                        append(gitState.branchName)
                        if (gitState.aheadCount > 0 || gitState.behindCount > 0) {
                            append(" +${gitState.aheadCount}/-${gitState.behindCount}")
                        }
                    },
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp).widthIn(max = 140.dp),
                )
            }
        }
        IconButton(onClick = onUndo, enabled = canUndoNow) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
        IconButton(onClick = onRedo, enabled = canRedoNow) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
        IconButton(onClick = onSave, enabled = tabs.getOrNull(selectedIndex)?.dirty == true) {
            Icon(Icons.Default.Save, "Save")
        }
        IconButton(onClick = onExecute, enabled = runnerAvailable) {
            if (runnerBusy) {
                Icon(Icons.Default.Stop, "Stop command", tint = KineticColors.error)
            } else {
                Icon(Icons.Default.PlayArrow, "Run a command", tint = if (runnerAvailable) KineticColors.primary else KineticColors.outline)
            }
        }
        IconButton(onClick = onOpenPalette) { Icon(Icons.Default.MoreVert, "All commands") }
    }
    if (compact) {
        Column(modifier.fillMaxWidth().background(KineticColors.surface)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) { actions() }
            if (tabs.isNotEmpty()) EditorTabStrip(tabs, selectedIndex, onSelectTab, onCloseTab)
        }
    } else {
        Row(
            modifier.fillMaxWidth().height(52.dp).background(KineticColors.surface).padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorTabStrip(tabs, selectedIndex, onSelectTab, onCloseTab, Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
private fun EditorTabStrip(
    tabs: List<EditorTab>,
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()
    LaunchedEffect(selectedIndex, tabs.size) {
        if (selectedIndex in tabs.indices) state.animateScrollToItem(selectedIndex)
    }
    LazyRow(modifier, state = state, verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(tabs, key = { _, tab -> tab.path }) { index, tab ->
            val selected = index == selectedIndex
            val accent = KineticColors.railAccent
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(48.dp)
                    .clickable { onSelectTab(index) }
                    .drawBehind {
                        if (selected) {
                            val bar = 2.dp.toPx()
                            drawRect(accent, Offset(0f, size.height - bar), Size(size.width, bar))
                        }
                    }
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = tab.fileName,
                    fontSize = 13.sp,
                    maxLines = 1,
                    color = when {
                        tab.conflicted -> KineticColors.error
                        selected -> KineticColors.onSurface
                        else -> KineticColors.onSurfaceVariant
                    },
                )
                IconButton(onClick = { onCloseTab(index) }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        // A dot marks unsaved work, as in most editors.
                        if (tab.dirty) Icons.Default.Circle else Icons.Default.Close,
                        contentDescription = if (tab.dirty) "Close ${tab.fileName}, unsaved" else "Close ${tab.fileName}",
                        tint = if (tab.dirty) KineticColors.primary else KineticColors.onSurfaceVariant,
                        modifier = Modifier.size(if (tab.dirty) 10.dp else 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun BreadcrumbBar(path: String, modifier: Modifier = Modifier) {
    val folder = path.substringBeforeLast('/', "")
    Text(
        text = buildAnnotatedString {
            if (folder.isNotEmpty()) {
                withStyle(SpanStyle(KineticColors.onSurfaceVariant)) { append(folder.replace("/", " / ") + " / ") }
            }
            append(path.substringAfterLast('/'))
        },
        fontSize = 12.sp,
        color = KineticColors.onSurface,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .background(KineticColors.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
fun KineticStatusBar(
    activeTab: EditorTab?,
    agentBusy: Boolean,
    gitState: GitRepoUiState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .background(KineticColors.background)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusText(if (gitState.available) gitState.branchName else "No git")
        if (gitState.available) {
            StatusText(
                "${gitState.stagedCount} staged, ${gitState.unstagedCount} changed, ${gitState.untrackedCount} new",
            )
        }
        Spacer(Modifier.weight(1f))
        if (agentBusy) StatusText("Agent working", KineticColors.primary)
        activeTab?.let { tab ->
            val position = remember(tab.content, tab.selectionStart) {
                val caret = tab.selectionStart.coerceIn(0, tab.content.length)
                val before = tab.content.substring(0, caret)
                "Ln ${before.count { it == '\n' } + 1}, Col ${caret - before.lastIndexOf('\n')}"
            }
            StatusText(position)
        }
    }
}

@Composable
private fun StatusText(text: String, color: Color = KineticColors.onSurfaceVariant) {
    Text(text, fontSize = 11.sp, color = color, fontFamily = FontFamily.Monospace, maxLines = 1)
}
