package com.tabletaide.ide.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.tabletaide.ide.ui.theme.KineticColors
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tabletaide.ide.data.AgentToolPolicyMode
import com.tabletaide.ide.data.AgentToolRiskClass
import com.tabletaide.ide.data.AgentTrustPolicyState
import com.tabletaide.ide.data.AuditEntry
import com.tabletaide.ide.data.LlmCredentialState
import com.tabletaide.ide.data.LlmProvider
import com.tabletaide.ide.ui.theme.KineticThemeMode
import kotlinx.coroutines.launch

private fun clampEditorAgentFraction(value: Float): Float = value.coerceIn(0.22f, 0.82f)

/** Snap editor fraction toward palette presets when drag ends ([TRACE: DOCS/ROADMAP.md] Epic 1.3). */
private fun snapEditorAgentFraction(value: Float): Float {
    val c = clampEditorAgentFraction(value)
    val presets = listOf(0.3f, 0.5f, 0.7f)
    val nearest = presets.minByOrNull { kotlin.math.abs(it - c) } ?: return c
    return if (kotlin.math.abs(nearest - c) <= 0.11f) nearest else c
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TabletIdeScreen(
    ideVm: IdeViewModel = hiltViewModel(),
    agentVm: AgentViewModel = hiltViewModel(),
) {
    val explorerTreeState by ideVm.explorerTreeUiState.collectAsState()
    val explorerTreeFilterQuery by ideVm.explorerTreeFilterQuery.collectAsState()
    val tabs by ideVm.tabs.collectAsState()
    val selectedTabIndex by ideVm.selectedTabIndex.collectAsState()
    val railSection by ideVm.railSection.collectAsState()
    val status by ideVm.status.collectAsState()
    val undoRedoEpoch by ideVm.undoRedoEpoch.collectAsState()
    val gitRepoState by ideVm.gitRepoState.collectAsState()
    val gitCommitDialogState by ideVm.gitCommitDialogState.collectAsState()
    val gitAuthDialogState by ideVm.gitAuthDialogState.collectAsState()
    val commandRunnerState by ideVm.commandRunnerState.collectAsState()
    val runCommandDialogState by ideVm.runCommandDialogState.collectAsState()

    val canUndoNow = remember(undoRedoEpoch, tabs, selectedTabIndex) {
        ideVm.canUndo()
    }
    val canRedoNow = remember(undoRedoEpoch, tabs, selectedTabIndex) {
        ideVm.canRedo()
    }
    val themeMode by ideVm.themeMode.collectAsState()

    val chatLines by agentVm.lines.collectAsState()
    val busy by agentVm.busy.collectAsState()
    val enhancingPrompt by agentVm.enhancingPrompt.collectAsState()
    val agentError by agentVm.error.collectAsState()
    val modelSelection by agentVm.selection.collectAsState()
    val modelPickerState by agentVm.modelPickerState.collectAsState()
    val credentials by agentVm.credentials.collectAsState()
    val telemetrySummary by agentVm.telemetrySummary.collectAsState()
    val auditEntries by agentVm.auditEntries.collectAsState()
    val auditLoading by agentVm.auditLoading.collectAsState()
    val composerDraft by agentVm.composerDraft.collectAsState()
    val trustPolicyState by agentVm.trustPolicyState.collectAsState()
    val agentToolApprovalState by agentVm.agentToolApprovalState.collectAsState()

    val explorerRecentsList by ideVm.explorerRecents.collectAsState()
    val explorerFavoritesList by ideVm.explorerFavorites.collectAsState()

    val activeTab = tabs.getOrNull(selectedTabIndex)
    val activePath = activeTab?.path
    val searchState by ideVm.searchState.collectAsState()
    val editorPrefs by ideVm.editorPrefs.collectAsState()

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasAllFilesAccess by remember { mutableStateOf(ideVm.hasAllFilesAccess()) }

    var dirtyCloseTabIndex by remember { mutableStateOf<Int?>(null) }
    var commandPaletteVisible by remember { mutableStateOf(false) }
    var commandPaletteQuery by remember { mutableStateOf("") }
    var apiKeysDialogVisible by remember { mutableStateOf(false) }
    var settingsDialogVisible by remember { mutableStateOf(false) }
    var auditTimelineVisible by remember { mutableStateOf(false) }
    var goToLineVisible by remember { mutableStateOf(false) }
    var editorAgentFraction by rememberSaveable { mutableFloatStateOf(0.65f) }
    val screenWidth = LocalConfiguration.current.screenWidthDp
    var sidePaneVisible by rememberSaveable { mutableStateOf(true) }
    var terminalVisible by rememberSaveable { mutableStateOf(true) }
    var agentVisible by rememberSaveable { mutableStateOf(screenWidth >= 1000) }
    var compactPane by rememberSaveable { mutableStateOf(CompactPane.Files) }
    var findVisible by rememberSaveable { mutableStateOf(false) }
    var terminalFocused by remember { mutableStateOf(false) }

    fun showSection(section: RailSection) {
        ideVm.setRailSection(section)
        sidePaneVisible = true
        compactPane = if (section == RailSection.Search) CompactPane.Search else CompactPane.Files
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> ideVm.persistDraftIfPossible()
                Lifecycle.Event.ON_RESUME -> {
                    hasAllFilesAccess = ideVm.hasAllFilesAccess()
                    ideVm.onAppResumed()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openFolder = rememberWorkspaceTreePicker(onTreePicked = ideVm::openWorkspaceRoot)

    // Built only while the palette is open, so it always reflects current state.
    val paletteCommands = if (!commandPaletteVisible) {
        emptyList()
    } else {
        listOf(
            PaletteCommand(
                title = "Open workspace",
                subtitle = "Pick a folder (SAF)",
                keywords = listOf("open", "folder", "saf", "project"),
                onInvoke = openFolder,
            ),
            PaletteCommand(
                title = "Focus explorer",
                subtitle = "Show file tree",
                keywords = listOf("explorer", "tree", "sidebar"),
                onInvoke = { showSection(RailSection.Explorer) },
            ),
            PaletteCommand(
                title = "Search in files",
                subtitle = "Ctrl+Shift+F",
                keywords = listOf("search", "find", "grep", "text"),
                onInvoke = { showSection(RailSection.Search) },
            ),
            PaletteCommand(
                title = "Find and replace",
                subtitle = "In the open file, Ctrl+F",
                keywords = listOf("find", "replace"),
                enabled = activeTab != null,
                onInvoke = {
                    compactPane = CompactPane.Editor
                    findVisible = true
                },
            ),
            PaletteCommand(
                title = "Go to line",
                subtitle = "Ctrl+G",
                keywords = listOf("line", "jump"),
                enabled = activeTab != null,
                onInvoke = { goToLineVisible = true },
            ),
            PaletteCommand(
                title = "Settings",
                subtitle = "Theme, editor and agent permissions",
                keywords = listOf("font", "wrap", "theme", "preferences"),
                onInvoke = { settingsDialogVisible = true },
            ),
            PaletteCommand(
                title = if (agentVisible) "Hide agent" else "Show agent",
                subtitle = "Agent chat panel",
                keywords = listOf("ai", "chat", "panel"),
                onInvoke = {
                    agentVisible = !agentVisible
                    compactPane = CompactPane.Agent
                },
            ),
            PaletteCommand(
                title = if (terminalVisible) "Hide terminal" else "Show terminal",
                subtitle = "Command output",
                keywords = listOf("shell", "panel", "output"),
                onInvoke = {
                    terminalVisible = !terminalVisible
                    compactPane = CompactPane.Terminal
                },
            ),
            PaletteCommand(
                title = "Save",
                subtitle = "Active tab",
                keywords = listOf("save"),
                enabled = tabs.isNotEmpty(),
                onInvoke = { ideVm.saveCurrentFile() },
            ),
            PaletteCommand(
                title = "Save all",
                subtitle = "All dirty tabs",
                keywords = listOf("save", "all"),
                enabled = tabs.any { it.dirty },
                onInvoke = { ideVm.saveAllDirtyTabs() },
            ),
            PaletteCommand(
                title = "Generate commit message",
                subtitle = if (gitRepoState.available) {
                    "AI draft from real git status and diff"
                } else {
                    "Open a git repo root first"
                },
                keywords = listOf("git", "commit", "message", "ai", "generate"),
                enabled = gitRepoState.available,
                onInvoke = { ideVm.showCommitDialog(autoGenerateMessage = true) },
            ),
            PaletteCommand(
                title = "Commit",
                subtitle = if (gitRepoState.available) {
                    "Review message and commit current repo changes"
                } else {
                    "Open a git repo root first"
                },
                keywords = listOf("git", "commit", "changes"),
                enabled = gitRepoState.available,
                onInvoke = { ideVm.showCommitDialog() },
            ),
            PaletteCommand(
                title = "Commit and push",
                subtitle = when {
                    !gitRepoState.available -> "Open a git repo root first"
                    !gitRepoState.canPush -> "Current branch needs a tracked upstream"
                    !gitRepoState.hasSavedAuth -> "Save an HTTPS git token first"
                    else -> "Commit current changes and push tracked branch"
                },
                keywords = listOf("git", "commit", "push", "publish", "remote"),
                enabled = gitRepoState.available,
                onInvoke = { ideVm.showCommitDialog() },
            ),
            PaletteCommand(
                title = "Save git credentials",
                subtitle = if (gitRepoState.remoteHost != null) {
                    "HTTPS token for ${gitRepoState.remoteHost}"
                } else {
                    "Open a git repo with an HTTPS remote first"
                },
                keywords = listOf("git", "token", "auth", "credentials", "pat", "push"),
                enabled = gitRepoState.remoteHost != null,
                onInvoke = { ideVm.showGitAuthDialog() },
            ),
            PaletteCommand(
                title = "Next tab",
                subtitle = "Cycle editor tabs forward",
                keywords = listOf("next", "tab", "cycle", "forward"),
                enabled = tabs.size > 1,
                onInvoke = {
                    val next = (selectedTabIndex + 1).mod(tabs.size)
                    ideVm.selectTab(next)
                },
            ),
            PaletteCommand(
                title = "Previous tab",
                subtitle = "Cycle editor tabs backward",
                keywords = listOf("previous", "tab", "cycle", "back"),
                enabled = tabs.size > 1,
                onInvoke = {
                    val prev = if (selectedTabIndex - 1 < 0) tabs.lastIndex else selectedTabIndex - 1
                    ideVm.selectTab(prev)
                },
            ),
            PaletteCommand(
                title = "Undo",
                subtitle = "Active buffer",
                keywords = listOf("undo"),
                enabled = canUndoNow,
                onInvoke = { ideVm.undo() },
            ),
            PaletteCommand(
                title = "Redo",
                subtitle = "Active buffer",
                keywords = listOf("redo"),
                enabled = canRedoNow,
                onInvoke = { ideVm.redo() },
            ),
            PaletteCommand(
                title = "Toggle favorite (active file)",
                subtitle = activePath?.substringAfterLast('/') ?: "No file open",
                keywords = listOf("star", "favorite", "favourite", "pin"),
                enabled = tabs.isNotEmpty(),
                onInvoke = { ideVm.toggleFavoriteActiveTab() },
            ),
            PaletteCommand(
                title = "API keys",
                subtitle = "Claude, Gemini, OpenAI, Grok, OpenRouter",
                keywords = listOf("api", "key", "keys", "llm", "provider", "ai", "openrouter", "grok"),
                enabled = !busy,
                onInvoke = { apiKeysDialogVisible = true },
            ),
            PaletteCommand(
                title = "Agent trust settings",
                subtitle = buildString {
                    append("Files ")
                    append(trustPolicyState.fileMutationMode.displayName)
                    append(" · Destructive ")
                    append(trustPolicyState.destructiveMode.displayName)
                    append(" · Commands ")
                    append(trustPolicyState.commandMode.displayName)
                },
                keywords = listOf("trust", "approval", "policy", "agent", "safety", "settings"),
                enabled = !busy,
                onInvoke = { settingsDialogVisible = true },
            ),
            PaletteCommand(
                title = "Theme: Dark",
                subtitle = "Studio dark mode",
                keywords = listOf("theme", "dark", "ui", "appearance"),
                enabled = themeMode != KineticThemeMode.DARK,
                onInvoke = { ideVm.setThemeMode(KineticThemeMode.DARK) },
            ),
            PaletteCommand(
                title = "Theme: Light",
                subtitle = "Bright workspace mode",
                keywords = listOf("theme", "light", "ui", "appearance"),
                enabled = themeMode != KineticThemeMode.LIGHT,
                onInvoke = { ideVm.setThemeMode(KineticThemeMode.LIGHT) },
            ),
            PaletteCommand(
                title = "Theme: High contrast",
                subtitle = "Extra visual contrast",
                keywords = listOf("theme", "contrast", "accessibility", "ui"),
                enabled = themeMode != KineticThemeMode.HIGH_CONTRAST,
                onInvoke = { ideVm.setThemeMode(KineticThemeMode.HIGH_CONTRAST) },
            ),
            PaletteCommand(
                title = "Audit timeline",
                subtitle = "Browse persistent agent tool history",
                keywords = listOf("audit", "history", "log", "agent", "timeline", "receipt"),
                enabled = true,
                onInvoke = { auditTimelineVisible = true },
            ),
            PaletteCommand(
                title = "Clear agent chat",
                subtitle = "Start a new conversation",
                keywords = listOf("clear", "chat", "agent", "ai"),
                enabled = !busy,
                onInvoke = { agentVm.clearConversation() },
            ),
            PaletteCommand(
                title = "Layout: editor 70% · agent 30%",
                subtitle = "Split preset",
                keywords = listOf("layout", "split", "70", "agent", "panel"),
                onInvoke = { editorAgentFraction = clampEditorAgentFraction(0.7f) },
            ),
            PaletteCommand(
                title = "Layout: editor 50% · agent 50%",
                subtitle = "Split preset",
                keywords = listOf("layout", "split", "50", "equal"),
                onInvoke = { editorAgentFraction = clampEditorAgentFraction(0.5f) },
            ),
            PaletteCommand(
                title = "Layout: editor 30% · agent 70%",
                subtitle = "Split preset",
                keywords = listOf("layout", "split", "30", "wide", "chat"),
                onInvoke = { editorAgentFraction = clampEditorAgentFraction(0.3f) },
            ),
            PaletteCommand(
                title = "Execute / Run",
                subtitle = when {
                    commandRunnerState.busy -> "Cancel the running command from the same shell"
                    commandRunnerState.available -> "Run a shell command in the current workspace"
                    else -> commandRunnerState.availabilityMessage ?: "Command execution unavailable"
                },
                keywords = listOf("run", "execute", "debug", "play"),
                enabled = commandRunnerState.available && !commandRunnerState.busy,
                onInvoke = ideVm::showRunCommandDialog,
            ),
            PaletteCommand(
                title = "Rerun last command",
                subtitle = commandRunnerState.lastCommand.ifBlank { "No previous command" },
                keywords = listOf("rerun", "run", "repeat", "terminal"),
                enabled = commandRunnerState.available &&
                    !commandRunnerState.busy &&
                    commandRunnerState.lastCommand.isNotBlank(),
                onInvoke = ideVm::rerunLastCommand,
            ),
            PaletteCommand(
                title = "Cancel running command",
                subtitle = commandRunnerState.currentCommand.ifBlank { "No command is active" },
                keywords = listOf("cancel", "stop", "kill", "terminal"),
                enabled = commandRunnerState.busy,
                onInvoke = ideVm::cancelRunningCommand,
            ),
            PaletteCommand(
                title = "Clear terminal output",
                subtitle = "Reset terminal, output, and debug panes",
                keywords = listOf("clear", "terminal", "output", "debug"),
                enabled = commandRunnerState.available,
                onInvoke = ideVm::clearRunnerOutput,
            ),
        )
    }

    LaunchedEffect(auditTimelineVisible) {
        if (auditTimelineVisible) agentVm.loadAuditEntries()
    }

    LaunchedEffect(status) {
        val s = status ?: return@LaunchedEffect
        snackbar.showSnackbar(s)
        ideVm.consumeStatus()
    }

    fun requestCloseTab(index: Int) {
        if (tabs.getOrNull(index)?.dirty == true) {
            dirtyCloseTabIndex = index
        } else {
            ideVm.closeTabUnchecked(index)
        }
    }

    dirtyCloseTabIndex?.let { closeIdx ->
        val label = tabs.getOrNull(closeIdx)?.fileName ?: "this file"
        AlertDialog(
            onDismissRequest = { dirtyCloseTabIndex = null },
            title = { Text("Unsaved changes") },
            text = { Text("Save changes to $label before closing?") },
            dismissButton = {
                Row {
                    TextButton(onClick = { dirtyCloseTabIndex = null }) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            ideVm.closeTabUnchecked(closeIdx)
                            dirtyCloseTabIndex = null
                        },
                    ) {
                        Text("Discard")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        ideVm.saveDirtyTabThenClose(closeIdx) {
                            dirtyCloseTabIndex = null
                        }
                    },
                ) {
                    Text("Save")
                }
            },
        )
    }

    if (apiKeysDialogVisible) {
        ApiKeysDialog(
            credentials = credentials,
            onDismiss = { apiKeysDialogVisible = false },
            onSave = { keys ->
                agentVm.setApiKeys(keys)
                scope.launch { snackbar.showSnackbar("API keys saved") }
            },
        )
    }
    if (settingsDialogVisible) {
        SettingsDialog(
            currentTheme = themeMode,
            trustPolicyState = trustPolicyState,
            onDismiss = { settingsDialogVisible = false },
            onThemeSelect = { mode ->
                ideVm.setThemeMode(mode)
            },
            onTrustModeSelect = agentVm::setTrustPolicyMode,
            editorPrefs = editorPrefs,
            onEditorPrefsChange = ideVm::setEditorPrefs,
        )
    }
    if (goToLineVisible && activeTab != null) {
        GoToLineDialog(
            lineCount = remember(activeTab.content) { activeTab.content.count { it == '\n' } + 1 },
            onDismiss = { goToLineVisible = false },
            onGo = {
                compactPane = CompactPane.Editor
                ideVm.goToLine(it)
            },
        )
    }
    GitCommitDialog(
        gitState = gitRepoState,
        dialogState = gitCommitDialogState,
        onDismiss = ideVm::hideCommitDialog,
        onDraftChange = ideVm::updateCommitDraftMessage,
        onAuthorNameChange = ideVm::updateCommitAuthorName,
        onAuthorEmailChange = ideVm::updateCommitAuthorEmail,
        onStageUntrackedChange = ideVm::updateCommitStageUntracked,
        onGenerateMessage = ideVm::generateCommitMessage,
        onCommit = { ideVm.commitChanges(pushAfterCommit = false) },
        onCommitAndPush = { ideVm.commitChanges(pushAfterCommit = true) },
        onPull = ideVm::pullTrackedBranch,
        onOpenGitAuth = ideVm::showGitAuthDialog,
    )
    GitAuthDialog(
        dialogState = gitAuthDialogState,
        onDismiss = ideVm::hideGitAuthDialog,
        onUsernameChange = ideVm::updateGitAuthUsername,
        onTokenChange = ideVm::updateGitAuthToken,
        onSave = ideVm::saveGitAuth,
    )
    RunCommandDialog(
        dialogState = runCommandDialogState,
        runnerState = commandRunnerState,
        onDismiss = ideVm::hideRunCommandDialog,
        onCommandChange = ideVm::updateRunCommandText,
        onRun = ideVm::executeRunCommandFromDialog,
    )
    AgentToolApprovalDialog(
        approvalState = agentToolApprovalState,
        runnerState = commandRunnerState,
        onApprove = agentVm::approvePendingTool,
        onDeny = agentVm::denyPendingTool,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (
                    commandPaletteVisible ||
                    apiKeysDialogVisible ||
                    settingsDialogVisible ||
                    auditTimelineVisible ||
                    gitCommitDialogState.visible ||
                    gitAuthDialogState.visible ||
                    agentToolApprovalState.visible
                ) {
                    return@onPreviewKeyEvent false
                }
                when {
                    e.key == Key.P && e.isCtrlPressed -> {
                        commandPaletteVisible = true
                        true
                    }
                    e.key == Key.F && e.isCtrlPressed -> {
                        if (e.isShiftPressed) {
                            showSection(RailSection.Search)
                        } else if (tabs.isNotEmpty()) {
                            compactPane = CompactPane.Editor
                            findVisible = true
                        }
                        true
                    }
                    e.key == Key.G && e.isCtrlPressed && tabs.isNotEmpty() -> {
                        goToLineVisible = true
                        true
                    }
                    e.key == Key.S && e.isCtrlPressed -> {
                        if (e.isShiftPressed) ideVm.saveAllDirtyTabs() else ideVm.saveCurrentFile()
                        true
                    }
                    e.key == Key.W && e.isCtrlPressed -> {
                        if (tabs.isNotEmpty()) requestCloseTab(selectedTabIndex)
                        true
                    }
                    e.key == Key.Tab && e.isCtrlPressed && tabs.size > 1 -> {
                        val next = if (e.isShiftPressed) {
                            if (selectedTabIndex - 1 < 0) tabs.lastIndex else selectedTabIndex - 1
                        } else {
                            (selectedTabIndex + 1).mod(tabs.size)
                        }
                        ideVm.selectTab(next)
                        true
                    }
                    else -> false
                }
            },
    ) {
        val openFile: (() -> Unit) -> Unit = { open ->
            open()
            compactPane = CompactPane.Editor
        }
        val sidePane: @Composable (RailSection, Modifier) -> Unit = { section, paneModifier ->
            when (section) {
                RailSection.Explorer -> FileTreePane(
                    rows = explorerTreeState.rows,
                    treeLoading = explorerTreeState.loading,
                    treeEmptyMessage = explorerTreeState.emptyMessage,
                    filterActive = explorerTreeState.filterActive,
                    treeFilterQuery = explorerTreeFilterQuery,
                    onTreeFilterQueryChange = ideVm::setExplorerTreeFilterQuery,
                    selectedPath = activePath,
                    favoritePaths = explorerFavoritesList,
                    recentPaths = explorerRecentsList,
                    hasWorkspaceRoot = ideVm.hasWorkspaceRoot(),
                    onOpenWorkspace = openFolder,
                    onSelectFile = { item -> openFile { ideVm.openOrSelectFile(item) } },
                    onToggleDirectory = ideVm::toggleExplorerDirectory,
                    onOpenPinnedPath = { path -> openFile { ideVm.openExplorerPinnedPath(path) } },
                    onToggleFavoritePath = ideVm::toggleExplorerFavorite,
                    onCreateFile = { parent, name -> openFile { ideVm.explorerCreateEmptyFile(parent, name) } },
                    onCreateFolderRelative = ideVm::explorerCreateFolder,
                    onRename = ideVm::explorerRename,
                    onDuplicate = ideVm::explorerDuplicateFile,
                    onDelete = ideVm::explorerDelete,
                    modifier = paneModifier,
                )
                RailSection.Search -> SearchPane(
                    state = searchState,
                    onQueryChange = ideVm::setSearchQuery,
                    onOpenHit = { hit -> openFile { ideVm.openAtLine(hit.path, hit.line) } },
                    modifier = paneModifier,
                )
            }
        }
        val editor: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(paneModifier) {
                activePath?.let { BreadcrumbBar(it) }
                CodeEditorPane(
                    tab = activeTab,
                    prefs = editorPrefs,
                    findVisible = findVisible,
                    onFindVisibleChange = { findVisible = it },
                    onEdit = ideVm::onEditorValueChange,
                    onUndo = ideVm::undo,
                    onRedo = ideVm::redo,
                    onScrollPxCommitted = ideVm::reportEditorScroll,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
        val terminal: @Composable (Modifier, (() -> Unit)?) -> Unit = { paneModifier, onCollapse ->
            TerminalPanel(
                runnerState = commandRunnerState,
                onRunCommand = { command ->
                    // Commands read the files on disk, so unsaved edits have to get there first.
                    scope.launch {
                        ideVm.flushDirtyTabs()
                        ideVm.runCommand(command)
                    }
                    true
                },
                onCancel = ideVm::cancelRunningCommand,
                onClear = ideVm::clearRunnerOutput,
                onFocusChange = { terminalFocused = it },
                onCollapse = onCollapse,
                modifier = paneModifier,
            )
        }
        val agent: @Composable (Modifier) -> Unit = { paneModifier ->
            AgentChatPanel(
                lines = chatLines,
                busy = busy,
                enhancingPrompt = enhancingPrompt,
                error = agentError,
                selection = modelSelection,
                credentials = credentials,
                modelPickerState = modelPickerState,
                telemetrySummary = telemetrySummary,
                composerDraft = composerDraft,
                onDraftChange = agentVm::updateComposerDraft,
                onSend = {
                    scope.launch {
                        ideVm.flushDirtyTabs()
                        agentVm.sendComposerDraft(ideVm.buildAgentWorkspaceContext())
                    }
                },
                onEnhancePrompt = { agentVm.enhanceComposerDraft(ideVm.buildAgentWorkspaceContext()) },
                onStop = agentVm::stopAgent,
                onClear = agentVm::clearConversation,
                onModelSelect = agentVm::setSelection,
                onLoadModels = { agentVm.loadModelCatalog(force = true) },
                onOpenApiKeys = { apiKeysDialogVisible = true },
                onRevertToolMutation = agentVm::revertToolMutation,
                onApplyToolMutation = agentVm::applyToolMutation,
                onRevertCommandMutation = agentVm::revertCommandMutation,
                onReapplyCommandMutation = agentVm::reapplyCommandMutation,
                modifier = paneModifier,
            )
        }
        val topBar: @Composable (Boolean) -> Unit = { compactBar ->
            KineticTopBar(
                tabs = tabs,
                selectedIndex = selectedTabIndex,
                compact = compactBar,
                canUndoNow = canUndoNow,
                canRedoNow = canRedoNow,
                gitState = gitRepoState,
                runnerAvailable = commandRunnerState.available,
                runnerBusy = commandRunnerState.busy,
                onSelectTab = { index -> openFile { ideVm.selectTab(index) } },
                onCloseTab = ::requestCloseTab,
                onSave = ideVm::saveCurrentFile,
                onUndo = ideVm::undo,
                onRedo = ideVm::redo,
                onOpenCommitDialog = { ideVm.showCommitDialog() },
                onExecute = {
                    if (commandRunnerState.busy) ideVm.cancelRunningCommand() else ideVm.showRunCommandDialog()
                },
                onOpenPalette = { commandPaletteVisible = true },
            )
        }
        val banner: @Composable () -> Unit = {
            CapabilityBanner(
                hasWorkspaceRoot = ideVm.hasWorkspaceRoot(),
                hasAllFilesAccess = hasAllFilesAccess,
                gitState = gitRepoState,
                runnerState = commandRunnerState,
                onOpenAllFilesAccess = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            },
                        )
                    }
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        // The on-screen keyboard takes half the height, so give what is left to the focused pane.
        val keyboardOpen = WindowInsets.isImeVisible
        BackHandler(enabled = findVisible) { findVisible = false }
        if (screenWidth < 720) {
            BackHandler(enabled = !findVisible && compactPane != CompactPane.Files) {
                compactPane = CompactPane.Files
            }
            Column(Modifier.fillMaxSize()) {
                topBar(true)
                if (!keyboardOpen) banner()
                val pane = Modifier.weight(1f).fillMaxWidth()
                val sideModifier = pane.background(KineticColors.surfaceContainerHigh)
                when (compactPane) {
                    CompactPane.Files -> sidePane(RailSection.Explorer, sideModifier)
                    CompactPane.Search -> sidePane(RailSection.Search, sideModifier)
                    CompactPane.Editor -> editor(pane)
                    CompactPane.Terminal -> terminal(pane, null)
                    CompactPane.Agent -> agent(pane)
                }
                if (!keyboardOpen) KineticBottomBar(compactPane) { compactPane = it }
            }
        } else {
            Row(Modifier.fillMaxSize()) {
                KineticNavRail(
                    openSection = railSection.takeIf { sidePaneVisible },
                    terminalVisible = terminalVisible,
                    agentVisible = agentVisible,
                    onSection = { section ->
                        if (sidePaneVisible && railSection == section) sidePaneVisible = false else showSection(section)
                    },
                    onToggleTerminal = { terminalVisible = !terminalVisible },
                    onToggleAgent = { agentVisible = !agentVisible },
                    onOpenSettings = { settingsDialogVisible = true },
                )
                if (sidePaneVisible) {
                    sidePane(
                        railSection,
                        Modifier.width(250.dp).fillMaxHeight().background(KineticColors.surfaceContainerHigh),
                    )
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    topBar(false)
                    if (!keyboardOpen) banner()
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val totalPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val editorWeight = clampEditorAgentFraction(editorAgentFraction)
                        Row(Modifier.fillMaxSize()) {
                            Column(Modifier.weight(editorWeight).fillMaxHeight()) {
                                editor(Modifier.weight(1f).fillMaxWidth())
                                if (terminalVisible && (!keyboardOpen || terminalFocused)) {
                                    terminal(Modifier.height(220.dp).fillMaxWidth()) { terminalVisible = false }
                                }
                            }
                            if (agentVisible) {
                                EditorAgentSplitDivider(
                                    totalWidthPx = totalPx,
                                    onDragFractionDelta = { delta ->
                                        editorAgentFraction = clampEditorAgentFraction(editorAgentFraction + delta)
                                    },
                                    onDragEnd = {
                                        editorAgentFraction = snapEditorAgentFraction(editorAgentFraction)
                                    },
                                )
                                agent(Modifier.weight(1f - editorWeight).fillMaxHeight())
                            }
                        }
                    }
                    if (!keyboardOpen) {
                        KineticStatusBar(activeTab = activeTab, agentBusy = busy, gitState = gitRepoState)
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp, start = 16.dp, end = 16.dp),
        )
        IdeCommandPalette(
            visible = commandPaletteVisible,
            query = commandPaletteQuery,
            onQueryChange = { commandPaletteQuery = it },
            commands = paletteCommands,
            onDismiss = {
                commandPaletteVisible = false
                commandPaletteQuery = ""
            },
        )
        AuditTimelinePanel(
            visible = auditTimelineVisible,
            entries = auditEntries,
            loading = auditLoading,
            onDismiss = { auditTimelineVisible = false },
            onClear = { agentVm.clearAuditEntries() },
            onRefresh = { agentVm.loadAuditEntries() },
        )
    }
}

@Composable
private fun SettingsDialog(
    currentTheme: KineticThemeMode,
    trustPolicyState: AgentTrustPolicyState,
    onDismiss: () -> Unit,
    onThemeSelect: (KineticThemeMode) -> Unit,
    onTrustModeSelect: (AgentToolRiskClass, AgentToolPolicyMode) -> Unit,
    editorPrefs: EditorPrefs,
    onEditorPrefsChange: (EditorPrefs) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Theme",
                    color = MaterialTheme.colorScheme.onSurface,
                )
                KineticThemeMode.entries.forEach { mode ->
                    SettingsRadioRow(
                        selected = currentTheme == mode,
                        label = mode.displayName,
                        onClick = { onThemeSelect(mode) },
                    )
                }

                Text(
                    "Editor",
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Font size ${editorPrefs.fontSizeSp}", Modifier.weight(1f))
                    IconButton(
                        onClick = { onEditorPrefsChange(editorPrefs.copy(fontSizeSp = editorPrefs.fontSizeSp - 1)) },
                        enabled = editorPrefs.fontSizeSp > EditorPrefs.FONT_RANGE.first,
                    ) { Icon(Icons.Default.Remove, "Smaller text") }
                    IconButton(
                        onClick = { onEditorPrefsChange(editorPrefs.copy(fontSizeSp = editorPrefs.fontSizeSp + 1)) },
                        enabled = editorPrefs.fontSizeSp < EditorPrefs.FONT_RANGE.last,
                    ) { Icon(Icons.Default.Add, "Larger text") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Wrap long lines", Modifier.weight(1f))
                    Switch(
                        checked = editorPrefs.wordWrap,
                        onCheckedChange = { onEditorPrefsChange(editorPrefs.copy(wordWrap = it)) },
                    )
                }

                Text(
                    "Agent trust",
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    "Read-only tools always run automatically. File and destructive tools can auto-run, ask, or be denied. Shell commands stay ask-or-deny only.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                TrustModeSection(
                    title = AgentToolRiskClass.FILE_MUTATION.displayName,
                    current = trustPolicyState.fileMutationMode,
                    onSelect = { onTrustModeSelect(AgentToolRiskClass.FILE_MUTATION, it) },
                )
                TrustModeSection(
                    title = AgentToolRiskClass.DESTRUCTIVE.displayName,
                    current = trustPolicyState.destructiveMode,
                    onSelect = { onTrustModeSelect(AgentToolRiskClass.DESTRUCTIVE, it) },
                )
                TrustModeSection(
                    title = AgentToolRiskClass.COMMAND.displayName,
                    current = trustPolicyState.commandMode,
                    availableModes = listOf(
                        AgentToolPolicyMode.ASK,
                        AgentToolPolicyMode.DENY,
                    ),
                    onSelect = { onTrustModeSelect(AgentToolRiskClass.COMMAND, it) },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun TrustModeSection(
    title: String,
    current: AgentToolPolicyMode,
    availableModes: List<AgentToolPolicyMode> = AgentToolPolicyMode.entries,
    onSelect: (AgentToolPolicyMode) -> Unit,
) {
    Text(
        title,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 12.dp),
    )
    availableModes.forEach { mode ->
        SettingsRadioRow(
            selected = current == mode,
            label = mode.displayName,
            onClick = { onSelect(mode) },
        )
    }
}

@Composable
private fun SettingsRadioRow(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
        )
        TextButton(onClick = onClick) {
            Text(label)
        }
    }
}

@Composable
private fun ApiKeysDialog(
    credentials: LlmCredentialState,
    onDismiss: () -> Unit,
    onSave: (Map<LlmProvider, String>) -> Unit,
) {
    var anthropicKey by remember(credentials.anthropicApiKey) {
        mutableStateOf(credentials.anthropicApiKey)
    }
    var geminiKey by remember(credentials.geminiApiKey) {
        mutableStateOf(credentials.geminiApiKey)
    }
    var openAiKey by remember(credentials.openAiApiKey) {
        mutableStateOf(credentials.openAiApiKey)
    }
    var grokKey by remember(credentials.grokApiKey) {
        mutableStateOf(credentials.grokApiKey)
    }
    var openRouterKey by remember(credentials.openRouterApiKey) {
        mutableStateOf(credentials.openRouterApiKey)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("API keys") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Keys are encrypted on this device and only sent to their own provider.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ApiKeyField("Claude (Anthropic)", anthropicKey, { anthropicKey = it })
                ApiKeyField("Gemini (Google)", geminiKey, { geminiKey = it })
                ApiKeyField("OpenAI", openAiKey, { openAiKey = it })
                ApiKeyField("Grok (xAI)", grokKey, { grokKey = it })
                ApiKeyField("OpenRouter", openRouterKey, { openRouterKey = it })
                Text(
                    "OpenRouter uses one key for hundreds of models via openrouter.ai. See openrouter.ai/models for slugs.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        mapOf(
                            LlmProvider.ANTHROPIC to anthropicKey,
                            LlmProvider.GEMINI to geminiKey,
                            LlmProvider.OPENAI to openAiKey,
                            LlmProvider.GROK to grokKey,
                            LlmProvider.OPENROUTER to openRouterKey,
                        ),
                    )
                    onDismiss()
                },
            ) {
                Text("Save")
            }
        },
    )
}

@Composable
private fun ApiKeyField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
    )
}

@Composable
private fun GoToLineDialog(lineCount: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var draft by remember { mutableStateOf("") }
    val line = draft.toIntOrNull()?.takeIf { it in 1..lineCount }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun go() {
        line?.let(onGo) ?: return
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to line") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { text -> draft = text.filter(Char::isDigit) },
                label = { Text("1 to $lineCount") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = ::go, enabled = line != null) { Text("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
