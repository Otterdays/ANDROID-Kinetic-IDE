package com.tabletaide.ide.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tabletaide.ide.IdeConstants
import com.tabletaide.ide.agent.GitCommitMessageService
import com.tabletaide.ide.data.CloneTargetResolver
import com.tabletaide.ide.data.CommandRunnerUiState
import com.tabletaide.ide.data.EditorSessionStore
import com.tabletaide.ide.data.ExplorerPinsStore
import com.tabletaide.ide.data.GitAuthDialogState
import com.tabletaide.ide.data.GitAuthEntry
import com.tabletaide.ide.data.GitHubApiClient
import com.tabletaide.ide.data.GitHubOAuthService
import com.tabletaide.ide.data.GitHubOAuthSettingsStore
import com.tabletaide.ide.data.GitHubOAuthUiState
import com.tabletaide.ide.data.GitHubRepo
import com.tabletaide.ide.data.GitHubRepoListState
import com.tabletaide.ide.data.GitCommitDialogState
import com.tabletaide.ide.data.GitCommitRequest
import com.tabletaide.ide.data.GitCommitService
import com.tabletaide.ide.data.GitAuthStore
import com.tabletaide.ide.data.GitCloneFailure
import com.tabletaide.ide.data.GitCloneRequest
import com.tabletaide.ide.data.GitCloneService
import com.tabletaide.ide.data.GitCloneSuccess
import com.tabletaide.ide.data.GitIdentity
import com.tabletaide.ide.data.GitIdentityStore
import com.tabletaide.ide.data.GitPullRequest
import com.tabletaide.ide.data.GitPullService
import com.tabletaide.ide.data.GitPushFailures
import com.tabletaide.ide.data.GitPushRequest
import com.tabletaide.ide.data.GitPushService
import com.tabletaide.ide.data.GitRepoUiState
import com.tabletaide.ide.data.GitRepositoryReady
import com.tabletaide.ide.data.GitRepositoryResolver
import com.tabletaide.ide.data.GitRemoteSpec
import com.tabletaide.ide.data.GitSavedAuthState
import com.tabletaide.ide.data.GitStatusService
import com.tabletaide.ide.data.GitStatusSnapshot
import com.tabletaide.ide.data.InAppCommandRunner
import com.tabletaide.ide.data.SupportedCloneTarget
import com.tabletaide.ide.data.PersistedEditorSnapshot
import com.tabletaide.ide.data.PersistedTab
import com.tabletaide.ide.data.RecentWorkspaceEntry
import com.tabletaide.ide.data.RecentWorkspacesStore
import com.tabletaide.ide.data.RunCommandDialogState
import com.tabletaide.ide.data.StarterProjectTemplate
import com.tabletaide.ide.data.WorkspaceChange
import com.tabletaide.ide.data.WorkspaceMutationBus
import com.tabletaide.ide.data.WorkspaceSearch
import com.tabletaide.ide.data.WorkspaceSearchState
import com.tabletaide.ide.data.WorkspaceRepository
import com.tabletaide.ide.ui.theme.KineticThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class EditorTab(
    val path: String,
    val fileName: String,
    val content: String,
    val lastPersisted: String,
    /** Vertical scroll pixel offset for the outer editor scroller ([TRACE: DOCS/ROADMAP.md] Epic 1.1). */
    val scrollPx: Int = 0,
    val selectionStart: Int = 0,
    val selectionEnd: Int = 0,
    /** Bumped when the text changes from outside the text field (undo, reload, jump to line). */
    val revision: Int = 0,
    /** The file changed on disk while this buffer had unsaved edits. Autosave must not clobber it. */
    val conflicted: Boolean = false,
) {
    val dirty: Boolean get() = content != lastPersisted
}

data class EditorPrefs(val fontSizeSp: Int = 14, val wordWrap: Boolean = false) {
    companion object {
        val FONT_RANGE = 10..28
    }
}

enum class RailSection { Explorer, Search }
enum class AppLaunchSurface { BOOTING, STARTUP_GATEWAY, IDE_SHELL }

private const val UndoDebounceMs = 450L
private const val SearchDebounceMs = 350L
private const val AutosaveIntervalMs = 45_000L
private const val DraftPeriodicMs = 12_000L
private const val MaxUndoSteps = 80
private const val MaxUndoStepsLargeBuffer = 24

@HiltViewModel
class IdeViewModel @Inject constructor(
    private val workspace: WorkspaceRepository,
    mutationBus: WorkspaceMutationBus,
    private val workspaceSearch: WorkspaceSearch,
    private val sessionStore: EditorSessionStore,
    private val explorerPins: ExplorerPinsStore,
    private val recentWorkspacesStore: RecentWorkspacesStore,
    private val gitAuthStore: GitAuthStore,
    private val githubOAuthService: GitHubOAuthService,
    private val githubOAuthSettings: GitHubOAuthSettingsStore,
    private val githubApiClient: GitHubApiClient,
    private val cloneTargetResolver: CloneTargetResolver,
    private val gitCloneService: GitCloneService,
    private val gitRepositoryResolver: GitRepositoryResolver,
    private val gitStatusService: GitStatusService,
    private val gitCommitService: GitCommitService,
    private val gitPushService: GitPushService,
    private val gitPullService: GitPullService,
    private val gitIdentityStore: GitIdentityStore,
    private val gitCommitMessageService: GitCommitMessageService,
    private val commandRunner: InAppCommandRunner,
    @param:ApplicationContext private val appContext: Context,
) : ViewModel() {
    private val uiPrefs by lazy {
        appContext.getSharedPreferences("kinetic_ui_settings", Context.MODE_PRIVATE)
    }
    private val themeModeKey = "theme_mode"

    val explorerRecents: StateFlow<List<String>> = explorerPins.recents
    val explorerFavorites: StateFlow<List<String>> = explorerPins.favorites
    val recentWorkspaces: StateFlow<List<RecentWorkspaceEntry>> = recentWorkspacesStore.entries

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<KineticThemeMode> = _themeMode.asStateFlow()

    private val _cloneUiState = MutableStateFlow(GitCloneUiState())
    val cloneUiState: StateFlow<GitCloneUiState> = _cloneUiState.asStateFlow()

    private val _githubOAuthState = MutableStateFlow(refreshGitHubOAuthState())
    val githubOAuthState: StateFlow<GitHubOAuthUiState> = _githubOAuthState.asStateFlow()

    private val _gitRepoState = MutableStateFlow(
        GitRepoUiState(message = "Open a git repository root to use commit and push."),
    )
    val gitRepoState: StateFlow<GitRepoUiState> = _gitRepoState.asStateFlow()

    private val _gitCommitDialogState = MutableStateFlow(GitCommitDialogState())
    val gitCommitDialogState: StateFlow<GitCommitDialogState> = _gitCommitDialogState.asStateFlow()

    private val _gitAuthDialogState = MutableStateFlow(GitAuthDialogState())
    val gitAuthDialogState: StateFlow<GitAuthDialogState> = _gitAuthDialogState.asStateFlow()

    private val _runCommandDialogState = MutableStateFlow(RunCommandDialogState())
    val runCommandDialogState: StateFlow<RunCommandDialogState> = _runCommandDialogState.asStateFlow()

    val commandRunnerState: StateFlow<CommandRunnerUiState> = commandRunner.uiState

    private val _appLaunchSurface = MutableStateFlow(AppLaunchSurface.BOOTING)
    val appLaunchSurface: StateFlow<AppLaunchSurface> = _appLaunchSurface.asStateFlow()

    private val _tabs = MutableStateFlow<List<EditorTab>>(emptyList())
    val tabs: StateFlow<List<EditorTab>> = _tabs.asStateFlow()

    private val _selectedTabIndex = MutableStateFlow(0)
    val selectedTabIndex: StateFlow<Int> = _selectedTabIndex.asStateFlow()

    private val _railSection = MutableStateFlow(RailSection.Explorer)
    val railSection: StateFlow<RailSection> = _railSection.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    private val _explorerTreeFilterQuery = MutableStateFlow("")
    val explorerTreeFilterQuery: StateFlow<String> = _explorerTreeFilterQuery.asStateFlow()

    private val _explorerTreeUiState = MutableStateFlow(
        ExplorerTreeUiState(emptyMessage = "Open a folder to browse files."),
    )
    /** Explorer rows after incremental loading + optional filter mode ([TRACE: DOCS/ROADMAP.md] Epic 1.2). */
    val explorerTreeUiState: StateFlow<ExplorerTreeUiState> = _explorerTreeUiState.asStateFlow()

    /** Bumps when undo stacks change without tab.content changing (Compose refresh). */
    private val _undoRedoEpoch = MutableStateFlow(0L)
    val undoRedoEpoch: StateFlow<Long> = _undoRedoEpoch.asStateFlow()

    private val undoByPath = mutableMapOf<String, ArrayDeque<String>>()
    private val redoByPath = mutableMapOf<String, ArrayDeque<String>>()
    private val burstBaselineByPath = mutableMapOf<String, String>()
    private val burstJobs = mutableMapOf<String, Job>()
    private val explorerNodesByPath = linkedMapOf<String, ExplorerTreeNode>()
    private val rootExplorerPaths = mutableListOf<String>()
    private val expandedExplorerDirectories = mutableSetOf<String>()
    private val loadingExplorerDirectories = mutableSetOf<String>()
    private var gitRefreshJob: Job? = null
    private var explorerTreeJob: Job? = null
    private var explorerFilterJob: Job? = null
    private var rootExplorerLoaded = false
    private var gitRepository: GitRepositoryReady? = null
    private var gitSnapshot: GitStatusSnapshot? = null

    private val _searchState = MutableStateFlow(WorkspaceSearchState())
    val searchState: StateFlow<WorkspaceSearchState> = _searchState.asStateFlow()
    private var searchJob: Job? = null

    private val _editorPrefs = MutableStateFlow(
        EditorPrefs(
            fontSizeSp = uiPrefs.getInt("editor_font_size", EditorPrefs().fontSizeSp),
            wordWrap = uiPrefs.getBoolean("editor_word_wrap", EditorPrefs().wordWrap),
        ),
    )
    val editorPrefs: StateFlow<EditorPrefs> = _editorPrefs.asStateFlow()

    init {
        mutationBus.changes
            .onEach(::onWorkspaceChange)
            .launchIn(viewModelScope)
        // Shell commands change files behind our back; resync once each one ends.
        commandRunner.uiState
            .map { it.completedRuns }
            .distinctUntilChanged()
            .drop(1)
            .onEach { syncWithDisk() }
            .launchIn(viewModelScope)
        commandRunner.events
            .onEach { _status.value = it }
            .launchIn(viewModelScope)
        viewModelScope.launch {
            while (isActive) {
                delay(AutosaveIntervalMs)
                if (workspace.hasRoot()) flushDirtyTabs()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(DraftPeriodicMs)
                persistDraftIfPossible()
            }
        }
        recentWorkspacesStore.pruneUnavailable(validPersistedWorkspaceUris())
        val restored = tryRestorePersistedSession()
        _appLaunchSurface.value = if (restored) {
            AppLaunchSurface.IDE_SHELL
        } else {
            AppLaunchSurface.STARTUP_GATEWAY
        }
        explorerPins.bindWorkspace(workspace.rootTreeUriOrNull())
        commandRunner.bindWorkspace(workspace.rootTreeUriOrNull())
    }

    fun hasWorkspaceRoot(): Boolean = workspace.hasRoot()

    private fun onWorkspaceChange(change: WorkspaceChange) {
        when (change) {
            is WorkspaceChange.Written -> if (!change.fromEditor) {
                val tab = _tabs.value.firstOrNull { it.path == change.path }
                when {
                    tab == null -> Unit
                    tab.dirty -> flagIfDiskDiffers(change.path)
                    else -> reloadTab(change.path)
                }
            }
            is WorkspaceChange.Deleted -> {
                // Tabs with unsaved edits stay open: they hold the only remaining copy.
                _tabs.value
                    .filter { isSameOrInside(it.path, change.path) && !it.dirty }
                    .forEach { tab -> closeTabUnchecked(_tabs.value.indexOfFirst { it.path == tab.path }) }
            }
            is WorkspaceChange.Renamed -> remapTabs(change.path, change.newPath)
        }
        refreshExplorerBranchForPath((change as? WorkspaceChange.Renamed)?.newPath ?: change.path)
    }

    /** Picks up outside edits: reloads clean tabs and flags dirty ones whose file has moved on. */
    fun syncWithDisk() {
        if (!workspace.hasRoot()) return
        _tabs.value.forEach { if (it.dirty) flagIfDiskDiffers(it.path) else reloadTab(it.path) }
        refreshTree()
    }

    private fun flagIfDiskDiffers(path: String) {
        viewModelScope.launch {
            val disk = workspace.readText(path).getOrNull() ?: return@launch
            val tab = _tabs.value.firstOrNull { it.path == path } ?: return@launch
            if (!tab.dirty || tab.conflicted || disk == tab.lastPersisted || disk == tab.content) return@launch
            markConflicted(path)
        }
    }

    private fun markConflicted(path: String) {
        updateTab(path) { it.copy(conflicted = true) }
        _status.value = "${path.substringAfterLast('/')} changed on disk while you were editing. " +
            "Save again to keep your version, or close the tab to discard it."
    }

    private fun updateTab(path: String, transform: (EditorTab) -> EditorTab) {
        _tabs.update { list -> list.map { if (it.path == path) transform(it) else it } }
    }

    private fun isSameOrInside(path: String, parent: String): Boolean =
        path == parent || path.startsWith("$parent/")

    /** Follows a renamed file, or every open file inside a renamed folder. */
    private fun remapTabs(oldPath: String, newPath: String) {
        val moved = _tabs.value.map { it.path }.filter { isSameOrInside(it, oldPath) }
        moved.forEach { from ->
            val to = newPath + from.removePrefix(oldPath)
            remapEditorStacks(from, to)
            updateTab(from) { it.copy(path = to, fileName = to.substringAfterLast('/')) }
        }
    }

    fun consumeStatus() {
        _status.value = null
    }

    /** Open tabs + active file + optional selection snippet for the LLM system prompt ([TRACE: DOCS/ROADMAP.md] Epic 2.3). */
    fun buildAgentWorkspaceContext(): String {
        if (!hasWorkspaceRoot()) return ""
        val tabs = _tabs.value
        if (tabs.isEmpty()) {
            return "Workspace is open; no files are open in the editor."
        }
        val paths = tabs.map { it.path }
        val active = tabs.getOrNull(_selectedTabIndex.value) ?: return ""
        val openList = paths.joinToString(", ")
        return buildString {
            append("Open editor tabs (paths relative to workspace): ")
            append(openList)
            append(". Active file: ")
            append(active.path)
            append(".")
            val selStart = active.selectionStart.coerceIn(0, active.content.length)
            val selEnd = active.selectionEnd.coerceIn(0, active.content.length)
            val lo = minOf(selStart, selEnd)
            val hi = maxOf(selStart, selEnd)
            if (hi > lo) {
                val snippet = active.content.substring(lo, hi).take(2_000)
                if (snippet.isNotEmpty()) {
                    append(" Non-empty selection in active file:\n```\n")
                    append(snippet)
                    append("\n```")
                }
            }
        }
    }

    fun setSearchQuery(query: String) {
        searchJob?.cancel()
        _searchState.value = WorkspaceSearchState(query = query)
        if (query.trim().length < 2 || !workspace.hasRoot()) return
        searchJob = viewModelScope.launch {
            delay(SearchDebounceMs)
            _searchState.update { it.copy(searching = true) }
            val (hits, capped) = workspaceSearch.search(query.trim())
            _searchState.value = WorkspaceSearchState(
                query = query,
                hits = hits,
                capped = capped,
                completed = true,
            )
        }
    }

    fun openAtLine(path: String, line: Int) {
        viewModelScope.launch {
            openOrSelectRelativePath(path, path.substringAfterLast('/'))
            goToLine(line)
        }
    }

    fun goToLine(line: Int) {
        val tab = _tabs.value.getOrNull(_selectedTabIndex.value) ?: return
        val offset = lineStartOffset(tab.content, line)
        updateTab(tab.path) {
            it.copy(selectionStart = offset, selectionEnd = offset, revision = it.revision + 1)
        }
    }

    fun setEditorPrefs(prefs: EditorPrefs) {
        val safe = prefs.copy(fontSizeSp = prefs.fontSizeSp.coerceIn(EditorPrefs.FONT_RANGE))
        uiPrefs.edit()
            .putInt("editor_font_size", safe.fontSizeSp)
            .putBoolean("editor_word_wrap", safe.wordWrap)
            .apply()
        _editorPrefs.value = safe
    }

    fun setRailSection(section: RailSection) {
        _railSection.value = section
    }

    fun setThemeMode(mode: KineticThemeMode) {
        if (_themeMode.value == mode) return
        uiPrefs.edit().putString(themeModeKey, mode.id).apply()
        _themeMode.value = mode
        _status.value = "Theme: ${mode.displayName}"
    }

    fun setExplorerTreeFilterQuery(query: String) {
        _explorerTreeFilterQuery.value = query
        if (!workspace.hasRoot()) {
            _explorerTreeUiState.value = ExplorerTreeUiState(
                emptyMessage = "Open a folder to browse files.",
                filterActive = query.isNotBlank(),
            )
            return
        }
        if (query.isBlank()) {
            explorerFilterJob?.cancel()
            recomputeExplorerTreeUiState()
        } else {
            reloadFilteredExplorerRows()
        }
    }

    fun toggleExplorerDirectory(path: String) {
        if (_explorerTreeFilterQuery.value.isNotBlank()) return
        val node = explorerNodesByPath[path] ?: return
        if (!node.item.isDirectory) return
        if (!expandedExplorerDirectories.add(path)) {
            expandedExplorerDirectories.remove(path)
            recomputeExplorerTreeUiState()
            return
        }
        recomputeExplorerTreeUiState()
        if (!node.childrenLoaded) {
            loadExplorerChildren(path, force = true)
        }
    }

    private fun resetExplorerTreeModel() {
        explorerTreeJob?.cancel()
        explorerFilterJob?.cancel()
        explorerNodesByPath.clear()
        rootExplorerPaths.clear()
        expandedExplorerDirectories.clear()
        loadingExplorerDirectories.clear()
        rootExplorerLoaded = false
        _explorerTreeUiState.value = ExplorerTreeUiState(
            emptyMessage = if (workspace.hasRoot()) null else "Open a folder to browse files.",
        )
    }

    private fun loadExplorerRoot(force: Boolean = false) {
        if (!workspace.hasRoot()) {
            resetExplorerTreeModel()
            return
        }
        if (!force && rootExplorerLoaded) {
            recomputeExplorerTreeUiState()
            return
        }
        explorerTreeJob?.cancel()
        _explorerTreeUiState.update { it.copy(loading = true, emptyMessage = null, filterActive = false) }
        explorerTreeJob = viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) { workspace.listDirectoryRows() }
            rows.fold(
                onSuccess = { treeRows ->
                    rootExplorerLoaded = true
                    replaceExplorerChildren(
                        parentPath = null,
                        children = treeRows.map(ExplorerItem.Companion::from),
                    )
                    recomputeExplorerTreeUiState()
                },
                onFailure = {
                    _status.value = it.message ?: "Could not load workspace tree."
                    _explorerTreeUiState.value = ExplorerTreeUiState(
                        loading = false,
                        emptyMessage = "Could not load workspace tree.",
                    )
                },
            )
        }
    }

    private fun loadExplorerChildren(path: String, force: Boolean = false) {
        val node = explorerNodesByPath[path] ?: return
        if (!node.item.isDirectory) return
        if (!force && node.childrenLoaded) {
            recomputeExplorerTreeUiState()
            return
        }
        if (!loadingExplorerDirectories.add(path)) return
        recomputeExplorerTreeUiState()
        viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) { workspace.listDirectoryRows(path) }
            loadingExplorerDirectories.remove(path)
            rows.fold(
                onSuccess = { treeRows ->
                    replaceExplorerChildren(
                        parentPath = path,
                        children = treeRows.map(ExplorerItem.Companion::from),
                    )
                    recomputeExplorerTreeUiState()
                },
                onFailure = {
                    _status.value = it.message ?: "Could not load $path"
                    recomputeExplorerTreeUiState()
                },
            )
        }
    }

    private fun reloadFilteredExplorerRows() {
        val query = _explorerTreeFilterQuery.value
        if (query.isBlank()) {
            recomputeExplorerTreeUiState()
            return
        }
        explorerFilterJob?.cancel()
        _explorerTreeUiState.update { it.copy(loading = true, emptyMessage = null, filterActive = true) }
        explorerFilterJob = viewModelScope.launch {
            val capturedQuery = query
            val filtered = withContext(Dispatchers.IO) {
                val rows = workspace.listTreeRows().map(ExplorerItem.Companion::from)
                filterExplorerItems(rows, capturedQuery)
            }
            if (_explorerTreeFilterQuery.value != capturedQuery) return@launch
            _explorerTreeUiState.value = ExplorerTreeUiState(
                rows = filtered.map { item ->
                    ExplorerVisibleRow(
                        item = item,
                        canExpand = false,
                    )
                },
                loading = false,
                emptyMessage = if (filtered.isEmpty()) {
                    "No files or folders match \"$capturedQuery\"."
                } else {
                    null
                },
                filterActive = true,
            )
        }
    }

    private fun recomputeExplorerTreeUiState() {
        val rows = buildVisibleExplorerRows(
            rootPaths = rootExplorerPaths.toList(),
            nodes = explorerNodesByPath,
            expandedPaths = expandedExplorerDirectories,
            loadingPaths = loadingExplorerDirectories,
        )
        val loading = !rootExplorerLoaded || loadingExplorerDirectories.isNotEmpty()
        _explorerTreeUiState.value = ExplorerTreeUiState(
            rows = rows,
            loading = loading,
            emptyMessage = when {
                !workspace.hasRoot() -> "Open a folder to browse files."
                rows.isEmpty() && !loading -> "This workspace is empty."
                else -> null
            },
            filterActive = false,
        )
    }

    private fun replaceExplorerChildren(parentPath: String?, children: List<ExplorerItem>) {
        val sortedChildren = sortExplorerItems(children)
        val previousChildren = if (parentPath == null) {
            rootExplorerPaths.toList()
        } else {
            explorerNodesByPath[parentPath]?.childPaths.orEmpty()
        }
        val nextChildPaths = sortedChildren.map { it.path }
        previousChildren
            .filterNot(nextChildPaths::contains)
            .forEach(::removeExplorerSubtree)

        sortedChildren.forEach { child ->
            val existing = explorerNodesByPath[child.path]
            explorerNodesByPath[child.path] = ExplorerTreeNode(
                item = child,
                childPaths = if (child.isDirectory) existing?.childPaths.orEmpty() else emptyList(),
                childrenLoaded = child.isDirectory && existing?.childrenLoaded == true,
            )
        }

        if (parentPath == null) {
            rootExplorerPaths.clear()
            rootExplorerPaths.addAll(nextChildPaths)
            return
        }

        val parentNode = explorerNodesByPath[parentPath] ?: return
        explorerNodesByPath[parentPath] = parentNode.copy(
            childPaths = nextChildPaths,
            childrenLoaded = true,
        )
    }

    private fun removeExplorerSubtree(path: String) {
        val node = explorerNodesByPath.remove(path) ?: return
        node.childPaths.forEach(::removeExplorerSubtree)
        expandedExplorerDirectories.remove(path)
        loadingExplorerDirectories.remove(path)
    }

    private fun refreshExplorerBranchForPath(path: String) {
        if (!workspace.hasRoot()) {
            resetExplorerTreeModel()
            return
        }
        if (_explorerTreeFilterQuery.value.isNotBlank()) {
            reloadFilteredExplorerRows()
            refreshGitState()
            return
        }
        val parentPath = path.substringBeforeLast('/', "")
        val refreshTarget = nearestLoadedExplorerDirectory(parentPath)
        if (refreshTarget == null) {
            loadExplorerRoot(force = true)
        } else if (refreshTarget.isEmpty()) {
            loadExplorerRoot(force = true)
        } else {
            loadExplorerChildren(refreshTarget, force = true)
        }
        refreshGitState()
    }

    private fun nearestLoadedExplorerDirectory(path: String): String? {
        var current = path.trim('/')
        while (true) {
            if (current.isEmpty()) {
                return if (rootExplorerLoaded) "" else null
            }
            val node = explorerNodesByPath[current]
            if (node?.childrenLoaded == true) return current
            current = current.substringBeforeLast('/', "")
        }
    }

    fun canUndo(): Boolean {
        val tab = _tabs.value.getOrNull(_selectedTabIndex.value) ?: return false
        val path = tab.path
        if (undoByPath[path]?.isNotEmpty() == true) return true
        val baseline = burstBaselineByPath[path] ?: return false
        return baseline != tab.content
    }

    fun canRedo(): Boolean {
        val path = _tabs.value.getOrNull(_selectedTabIndex.value)?.path ?: return false
        return redoByPath[path]?.isNotEmpty() == true
    }

    fun undo() {
        val idx = _selectedTabIndex.value
        val tab = _tabs.value.getOrNull(idx) ?: return
        val path = tab.path
        commitPendingBurstImmediately(path)
        val stack = undoByPath[path] ?: return
        val prev = stack.removeLastOrNull() ?: return
        redoByPath.getOrPut(path) { ArrayDeque() }.addLast(tab.content)
        _tabs.update { list ->
            list.mapIndexed { i, t ->
                if (i == idx) {
                    val nl = prev.length
                    t.copy(
                        content = prev,
                        revision = t.revision + 1,
                        selectionStart = t.selectionStart.coerceIn(0, nl),
                        selectionEnd = t.selectionEnd.coerceIn(0, nl),
                    )
                } else {
                    t
                }
            }
        }
        bumpUndoRedo()
    }

    fun redo() {
        val idx = _selectedTabIndex.value
        val tab = _tabs.value.getOrNull(idx) ?: return
        val path = tab.path
        commitPendingBurstImmediately(path)
        val rstack = redoByPath[path] ?: return
        val next = rstack.removeLastOrNull() ?: return
        undoByPath.getOrPut(path) { ArrayDeque() }.addLast(tab.content)
        _tabs.update { list ->
            list.mapIndexed { i, t ->
                if (i == idx) {
                    val nl = next.length
                    t.copy(
                        content = next,
                        revision = t.revision + 1,
                        selectionStart = t.selectionStart.coerceIn(0, nl),
                        selectionEnd = t.selectionEnd.coerceIn(0, nl),
                    )
                } else {
                    t
                }
            }
        }
        bumpUndoRedo()
    }

    fun openWorkspaceRoot(treeUri: Uri) {
        viewModelScope.launch { switchWorkspace(treeUri) }
    }

    /** False when unsaved work in the current workspace could not be written, so we stayed put. */
    private suspend fun switchWorkspace(treeUri: Uri): Boolean {
        if (workspace.hasRoot()) {
            flushDirtyTabs()
            _tabs.value.firstOrNull { it.dirty }?.let { unsaved ->
                _status.value = "${unsaved.fileName} has unsaved changes. Save or close it before switching."
                return false
            }
        }
        burstJobs.values.forEach { it.cancel() }
        burstJobs.clear()
        burstBaselineByPath.clear()
        undoByPath.clear()
        redoByPath.clear()
        searchJob?.cancel()
        _searchState.value = WorkspaceSearchState()
        _explorerTreeFilterQuery.value = ""
        _tabs.value = emptyList()
        _selectedTabIndex.value = 0
        workspace.setRootFromUri(treeUri)
        resetExplorerTreeModel()
        explorerPins.bindWorkspace(treeUri)
        commandRunner.bindWorkspace(treeUri)
        recentWorkspacesStore.recordWorkspace(treeUri, workspace.displayNameForTreeUri(treeUri))
        refreshTree()
        _status.value = "Workspace opened"
        _railSection.value = RailSection.Explorer
        _appLaunchSurface.value = AppLaunchSurface.IDE_SHELL
        _cloneUiState.value = GitCloneUiState()
        _gitCommitDialogState.value = GitCommitDialogState()
        bumpUndoRedo()
        persistDraftIfPossible()
        return true
    }

    /** Best-effort session restore ([TRACE: DOCS/ROADMAP.md] Epic 1.1 crash-safe drafts). */
    fun tryRestorePersistedSession(): Boolean {
        val snapshot = sessionStore.loadSnapshotOrNull() ?: return false
        if (!_hasPersistPermission(snapshot.workspaceUri)) return false
        val uri = Uri.parse(snapshot.workspaceUri)
        workspace.setRootFromUri(uri)
        resetExplorerTreeModel()
        recentWorkspacesStore.recordWorkspace(uri, workspace.displayNameForTreeUri(uri))
        refreshTree()
        val restored = snapshot.tabs.map { row ->
            EditorTab(
                path = row.path,
                fileName = row.fileName,
                content = row.content,
                lastPersisted = row.lastPersisted,
                scrollPx = row.scrollPx,
                selectionStart = row.selectionStart,
                selectionEnd = row.selectionEnd,
            )
        }
        _tabs.value = restored
        _selectedTabIndex.value = if (restored.isEmpty()) {
            0
        } else {
            snapshot.selectedIndex.coerceIn(0, restored.lastIndex)
        }
        val keep = restored.mapTo(mutableSetOf()) { it.path }
        undoByPath.keys.filter { it !in keep }.forEach { key ->
            undoByPath.remove(key)
            redoByPath.remove(key)
        }
        burstBaselineByPath.clear()
        burstJobs.values.forEach { it.cancel() }
        burstJobs.clear()
        bumpUndoRedo()
        if (restored.isNotEmpty()) {
            _status.value = "Restored previous session (${restored.size} buffers)"
            // The files may have changed since the snapshot was taken.
            restored.forEach { if (it.dirty) flagIfDiskDiffers(it.path) else reloadTab(it.path) }
        }
        return true
    }

    fun openRecentWorkspace(uriString: String) {
        if (!_hasPersistPermission(uriString)) {
            recentWorkspacesStore.removeWorkspace(uriString)
            _status.value = "Workspace permission expired. Pick the folder again."
            return
        }
        openWorkspaceRoot(Uri.parse(uriString))
    }

    fun createStarterProject(
        parentTreeUri: Uri,
        projectName: String,
        template: StarterProjectTemplate,
    ) {
        viewModelScope.launch {
            workspace.createStarterProject(parentTreeUri, projectName, template).fold(
                onSuccess = { projectTreeUri ->
                    if (switchWorkspace(projectTreeUri)) {
                        _status.value = "Created project ${projectName.trim()}"
                    }
                },
                onFailure = { _status.value = it.message },
            )
        }
    }

    fun peekSavedGitAuth(repoUrl: String): GitSavedAuthState? {
        val remote = GitRemoteSpec.parseHttps(repoUrl) ?: return null
        return gitAuthStore.peek(remote.host)
    }

    fun hasAllFilesAccess(): Boolean = com.tabletaide.ide.data.hasAllFilesAccess()

    fun clearCloneFeedback() {
        _cloneUiState.value = GitCloneUiState()
    }

    fun setGitHubOAuthClientId(clientId: String) {
        val trimmed = clientId.trim()
        if (trimmed.isEmpty()) {
            _githubOAuthState.update {
                it.copy(errorMessage = "Enter your GitHub OAuth App Client ID.")
            }
            return
        }
        githubOAuthSettings.setClientId(trimmed)
        _githubOAuthState.value = refreshGitHubOAuthState()
    }

    fun beginGitHubSignIn(): android.net.Uri? {
        if (!githubOAuthSettings.isConfigured()) {
            _githubOAuthState.update {
                it.copy(errorMessage = "Save your GitHub OAuth App Client ID first.")
            }
            return null
        }
        return githubOAuthService.beginAuthorization().fold(
            onSuccess = { uri ->
                _githubOAuthState.update {
                    it.copy(authorizing = true, errorMessage = null)
                }
                uri
            },
            onFailure = { error ->
                _githubOAuthState.update {
                    it.copy(errorMessage = error.message ?: "Could not start GitHub sign-in.")
                }
                null
            },
        )
    }

    fun cancelGitHubSignIn() {
        githubOAuthService.cancelPendingAuthorization()
        _githubOAuthState.value = refreshGitHubOAuthState().copy(authorizing = false)
    }

    fun completeGitHubSignIn(callbackUri: Uri) {
        viewModelScope.launch {
            _githubOAuthState.update { it.copy(authorizing = true, errorMessage = null) }
            githubOAuthService.completeAuthorization(callbackUri).fold(
                onSuccess = {
                    _githubOAuthState.value = refreshGitHubOAuthState().copy(
                        authorizing = false,
                        repoList = GitHubRepoListState(),
                    )
                    loadGitHubRepos(force = true)
                },
                onFailure = { error ->
                    _githubOAuthState.value = refreshGitHubOAuthState().copy(
                        authorizing = false,
                        errorMessage = error.message ?: "GitHub sign-in failed.",
                    )
                },
            )
        }
    }

    fun loadGitHubRepos(force: Boolean = false) {
        val current = _githubOAuthState.value
        if (!current.session.signedIn) return
        if (current.repoList.loading) return
        if (current.repoList.loaded && !force) return
        viewModelScope.launch {
            _githubOAuthState.update {
                it.copy(repoList = it.repoList.copy(loading = true, errorMessage = null))
            }
            githubApiClient.listAccessibleRepos().fold(
                onSuccess = { repos ->
                    _githubOAuthState.update {
                        it.copy(
                            repoList = GitHubRepoListState(
                                loading = false,
                                loaded = true,
                                repos = repos,
                            ),
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { error ->
                    _githubOAuthState.update {
                        it.copy(
                            repoList = it.repoList.copy(
                                loading = false,
                                loaded = true,
                                errorMessage = error.message ?: "Failed to load repositories.",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun signOutGitHub() {
        githubOAuthService.signOut()
        _githubOAuthState.value = refreshGitHubOAuthState()
    }

    fun cloneGitHubRepository(parentTreeUri: Uri, repo: GitHubRepo) {
        cloneRepository(
            parentTreeUri = parentTreeUri,
            repoUrl = repo.cloneUrl,
            usernameInput = "",
            tokenInput = "",
            useSavedToken = true,
            saveToken = true,
        )
    }

    private fun refreshGitHubOAuthState(): GitHubOAuthUiState {
        return GitHubOAuthUiState(
            oauthConfigured = githubOAuthSettings.isConfigured(),
            session = githubOAuthService.currentSession(),
        )
    }

    fun showCommitDialog(autoGenerateMessage: Boolean = false) {
        viewModelScope.launch {
            val state = resolveGitSnapshot(refreshUi = true) ?: run {
                _status.value = _gitRepoState.value.message
                return@launch
            }
            val (_, snapshot) = state
            val identity = preferredIdentity(snapshot)
            _gitCommitDialogState.value = GitCommitDialogState(
                visible = true,
                draftMessage = _gitCommitDialogState.value.draftMessage,
                authorName = identity.name,
                authorEmail = identity.email,
                stageUntracked = true,
            )
            if (autoGenerateMessage && !snapshot.clean) {
                generateCommitMessage()
            }
        }
    }

    fun hideCommitDialog() {
        _gitCommitDialogState.value = GitCommitDialogState()
    }

    fun showGitAuthDialog(host: String? = null) {
        val targetHost = host?.trim()?.lowercase().orEmpty().ifBlank {
            _gitRepoState.value.remoteHost.orEmpty()
        }
        if (targetHost.isBlank()) {
            _status.value = "Open a git repo with an HTTPS upstream before saving credentials."
            return
        }
        val saved = gitAuthStore.peek(targetHost)
        _gitAuthDialogState.value = GitAuthDialogState(
            visible = true,
            host = targetHost,
            username = saved?.suggestedUsername
                ?: com.tabletaide.ide.data.defaultGitUsernameForHost(targetHost),
        )
    }

    fun hideGitAuthDialog() {
        _gitAuthDialogState.value = GitAuthDialogState()
    }

    fun updateGitAuthUsername(username: String) {
        _gitAuthDialogState.update { it.copy(username = username, errorMessage = null) }
    }

    fun updateGitAuthToken(token: String) {
        _gitAuthDialogState.update { it.copy(token = token, errorMessage = null) }
    }

    fun saveGitAuth() {
        val dialog = _gitAuthDialogState.value
        if (dialog.busy || dialog.host.isBlank()) return
        val token = dialog.token.trim()
        if (token.isEmpty()) {
            _gitAuthDialogState.update { it.copy(errorMessage = "Enter a personal access token.") }
            return
        }
        _gitAuthDialogState.update { it.copy(busy = true, errorMessage = null) }
        gitAuthStore.save(
            GitAuthEntry(
                host = dialog.host,
                username = dialog.username.trim().ifEmpty {
                    com.tabletaide.ide.data.defaultGitUsernameForHost(dialog.host)
                },
                token = token,
            ),
        )
        _gitAuthDialogState.value = GitAuthDialogState()
        _status.value = "Saved git credentials for ${dialog.host}"
        refreshGitState()
    }

    fun showRunCommandDialog(prefill: String = commandRunnerState.value.lastCommand) {
        val runnerState = commandRunnerState.value
        if (!runnerState.available) {
            _status.value = runnerState.availabilityMessage ?: "Command execution is unavailable."
            return
        }
        _runCommandDialogState.value = RunCommandDialogState(
            visible = true,
            command = prefill,
        )
    }

    fun hideRunCommandDialog() {
        _runCommandDialogState.value = RunCommandDialogState()
    }

    fun updateRunCommandText(command: String) {
        _runCommandDialogState.update { it.copy(command = command, errorMessage = null) }
    }

    fun executeRunCommandFromDialog() {
        val command = _runCommandDialogState.value.command.trim()
        commandRunner.run(command).fold(
            onSuccess = {
                _runCommandDialogState.value = RunCommandDialogState()
            },
            onFailure = {
                _runCommandDialogState.update { state ->
                    state.copy(errorMessage = it.message ?: "Could not start the command.")
                }
            },
        )
    }

    /** Runs a line typed into the terminal. True when it started. */
    fun runCommand(command: String): Boolean = commandRunner.run(command)
        .onFailure { _status.value = it.message ?: "Could not start the command." }
        .isSuccess

    fun rerunLastCommand() {
        commandRunner.rerunLastCommand().onFailure {
            _status.value = it.message ?: "No previous command is available to rerun."
        }
    }

    fun cancelRunningCommand() {
        commandRunner.cancel()
    }

    fun clearRunnerOutput() {
        commandRunner.clearOutput()
    }

    fun updateCommitDraftMessage(message: String) {
        _gitCommitDialogState.update { it.copy(draftMessage = message) }
    }

    fun updateCommitAuthorName(name: String) {
        _gitCommitDialogState.update { it.copy(authorName = name) }
    }

    fun updateCommitAuthorEmail(email: String) {
        _gitCommitDialogState.update { it.copy(authorEmail = email) }
    }

    fun updateCommitStageUntracked(enabled: Boolean) {
        _gitCommitDialogState.update { it.copy(stageUntracked = enabled) }
    }

    fun generateCommitMessage() {
        if (_gitCommitDialogState.value.generatingMessage || _gitCommitDialogState.value.busy) return
        viewModelScope.launch {
            val currentDialog = _gitCommitDialogState.value
            val state = resolveGitSnapshot(refreshUi = true) ?: run {
                _gitCommitDialogState.update {
                    it.copy(errorMessage = _gitRepoState.value.message)
                }
                return@launch
            }
            val (repository, snapshot) = state
            if (snapshot.clean) {
                _gitCommitDialogState.update {
                    it.copy(errorMessage = "No repo changes available for a commit message.")
                }
                return@launch
            }
            _gitCommitDialogState.update {
                it.copy(
                    visible = true,
                    draftMessage = currentDialog.draftMessage,
                    generatingMessage = true,
                    busy = false,
                    errorMessage = null,
                    progressMessage = "Generating commit message…",
                )
            }
            val gitContext = gitStatusService.buildAiContext(repository, snapshot)
            val prompt = gitContext.getOrElse {
                _gitCommitDialogState.update { state ->
                    state.copy(
                        generatingMessage = false,
                        progressMessage = null,
                        errorMessage = it.message ?: "Could not build git context for AI message generation.",
                    )
                }
                return@launch
            }
            val generated = gitCommitMessageService.generateCommitMessage(prompt)
            generated.fold(
                onSuccess = { message ->
                    _gitCommitDialogState.update { state ->
                        state.copy(
                            draftMessage = message,
                            generatingMessage = false,
                            progressMessage = null,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = {
                    _gitCommitDialogState.update { state ->
                        state.copy(
                            generatingMessage = false,
                            progressMessage = null,
                            errorMessage = it.message ?: "Commit message generation failed.",
                        )
                    }
                },
            )
        }
    }

    fun commitChanges(pushAfterCommit: Boolean) {
        if (_gitCommitDialogState.value.busy || _gitCommitDialogState.value.generatingMessage) return
        viewModelScope.launch {
            val currentDialog = _gitCommitDialogState.value
            val state = resolveGitSnapshot(refreshUi = true) ?: run {
                _gitCommitDialogState.update {
                    it.copy(errorMessage = _gitRepoState.value.message)
                }
                return@launch
            }
            val (repository, snapshot) = state
            if (snapshot.clean) {
                if (pushAfterCommit && snapshot.aheadCount > 0) {
                    _gitCommitDialogState.update {
                        it.copy(
                            busy = true,
                            progressMessage = "Pushing tracked branch…",
                            errorMessage = null,
                        )
                    }
                    pushTrackedBranch(repository, snapshot).fold(
                        onSuccess = {
                            resolveGitSnapshot(refreshUi = true)
                            _gitCommitDialogState.value = GitCommitDialogState()
                            _status.value = it.message
                        },
                        onFailure = {
                            resolveGitSnapshot(refreshUi = true)
                            _gitCommitDialogState.update { dialog ->
                                dialog.copy(
                                    busy = false,
                                    progressMessage = null,
                                    errorMessage = it.message ?: "Push failed.",
                                )
                            }
                        },
                    )
                    return@launch
                }
                _gitCommitDialogState.update {
                    it.copy(errorMessage = "No changes available to commit.")
                }
                return@launch
            }
            if (pushAfterCommit && !snapshot.hasTrackedUpstream) {
                _gitCommitDialogState.update {
                    it.copy(errorMessage = "Current branch has no tracked upstream yet.")
                }
                return@launch
            }
            if (pushAfterCommit && !_gitRepoState.value.pushReady) {
                val authHost = _gitRepoState.value.remoteHost
                if (authHost != null && !_gitRepoState.value.hasSavedAuth) {
                    _gitCommitDialogState.update {
                        it.copy(errorMessage = "Save an HTTPS git token for $authHost before pushing.")
                    }
                    showGitAuthDialog(authHost)
                } else {
                    _gitCommitDialogState.update {
                        it.copy(errorMessage = _gitRepoState.value.message ?: "Push is unavailable.")
                    }
                }
                return@launch
            }
            val author = GitIdentity(
                name = currentDialog.authorName,
                email = currentDialog.authorEmail,
            )
            _gitCommitDialogState.update {
                it.copy(
                    busy = true,
                    progressMessage = if (pushAfterCommit) {
                        "Committing and pushing…"
                    } else {
                        "Committing…"
                    },
                    errorMessage = null,
                )
            }
            val commitResult = gitCommitService.commit(
                request = GitCommitRequest(
                    repository = repository,
                    message = currentDialog.draftMessage,
                    author = author,
                    stageUntracked = currentDialog.stageUntracked,
                ),
                onProgress = { progress ->
                    _gitCommitDialogState.update { dialog ->
                        dialog.copy(
                            busy = true,
                            progressMessage = progress,
                            errorMessage = null,
                        )
                    }
                },
            )
            val commit = commitResult.getOrElse {
                _gitCommitDialogState.update { dialog ->
                    dialog.copy(
                        busy = false,
                        progressMessage = null,
                        errorMessage = it.message ?: "Commit failed.",
                    )
                }
                return@launch
            }
            if (!pushAfterCommit) {
                gitIdentityStore.save(author)
                resolveGitSnapshot(refreshUi = true)
                _gitCommitDialogState.value = GitCommitDialogState()
                _status.value = "Committed ${commit.shortCommitId} on ${commit.branchName}"
                return@launch
            }
            val upstreamBranch = snapshot.upstreamBranch
            val remoteName = snapshot.upstreamRemoteName
            val remoteUrl = snapshot.upstreamRemoteUrl
            if (upstreamBranch.isNullOrBlank() || remoteName.isNullOrBlank() || remoteUrl.isNullOrBlank()) {
                resolveGitSnapshot(refreshUi = true)
                _gitCommitDialogState.update { dialog ->
                    dialog.copy(
                        busy = false,
                        progressMessage = null,
                        errorMessage = "Commit succeeded, but the current branch has no tracked upstream.",
                    )
                }
                _status.value = "Committed ${commit.shortCommitId} locally. Push was skipped."
                return@launch
            }
            pushTrackedBranch(repository, snapshot).fold(
                onSuccess = {
                    gitIdentityStore.save(author)
                    resolveGitSnapshot(refreshUi = true)
                    _gitCommitDialogState.value = GitCommitDialogState()
                    _status.value = "Committed ${commit.shortCommitId} and pushed ${snapshot.branchName}"
                },
                onFailure = {
                    resolveGitSnapshot(refreshUi = true)
                    _gitCommitDialogState.update { dialog ->
                        dialog.copy(
                            busy = false,
                            progressMessage = null,
                            errorMessage = (it.message ?: "Push failed.") +
                                " Commit ${commit.shortCommitId} was created locally.",
                        )
                    }
                    _status.value = "Commit ${commit.shortCommitId} created locally, but push failed."
                },
            )
        }
    }

    fun clearSavedGitAuth(repoUrl: String) {
        val remote = GitRemoteSpec.parseHttps(repoUrl) ?: return
        gitAuthStore.clear(remote.host)
        _cloneUiState.value = GitCloneUiState()
    }

    fun cloneRepository(
        parentTreeUri: Uri,
        repoUrl: String,
        usernameInput: String,
        tokenInput: String,
        useSavedToken: Boolean,
        saveToken: Boolean,
    ) {
        viewModelScope.launch {
            val remote = GitRemoteSpec.parseHttps(repoUrl)
            if (remote == null) {
                _cloneUiState.value = GitCloneUiState(
                    errorMessage = "Enter a valid HTTPS repository URL.",
                )
                return@launch
            }
            val savedAuth = gitAuthStore.load(remote.host)
            val username = usernameInput.trim().ifEmpty {
                savedAuth?.username ?: com.tabletaide.ide.data.defaultGitUsernameForHost(remote.host)
            }
            val token = when {
                useSavedToken -> savedAuth?.token.orEmpty()
                else -> tokenInput.trim()
            }
            if (token.isBlank()) {
                _cloneUiState.value = GitCloneUiState(
                    errorMessage = "A personal access token is required for HTTPS clone.",
                )
                return@launch
            }
            when (val target = cloneTargetResolver.resolve(parentTreeUri, remote)) {
                is SupportedCloneTarget -> {
                    _cloneUiState.value = GitCloneUiState(
                        busy = true,
                        progressMessage = "Preparing clone…",
                    )
                    when (
                        val result = gitCloneService.clone(
                            request = GitCloneRequest(
                                remote = remote,
                                target = target,
                                username = username,
                                token = token,
                                saveAuth = saveToken || useSavedToken,
                            ),
                            onProgress = { message ->
                                _cloneUiState.value = GitCloneUiState(
                                    busy = true,
                                    progressMessage = message,
                                )
                            },
                        )
                    ) {
                        is GitCloneSuccess -> {
                            val repoTreeUri =
                                workspace.childTreeUri(parentTreeUri, result.remote.repoName)
                            if (repoTreeUri == null) {
                                _cloneUiState.value = GitCloneUiState(
                                    errorMessage = "Clone finished but Kinetic could not reopen the cloned repo. Open it manually from the chosen folder.",
                                )
                                return@launch
                            }
                            if (switchWorkspace(repoTreeUri)) {
                                _status.value = "Cloned ${result.remote.repoName}"
                            } else {
                                _cloneUiState.value = GitCloneUiState()
                            }
                        }
                        is GitCloneFailure -> {
                            _cloneUiState.value = GitCloneUiState(
                                errorMessage = result.error.userMessage,
                            )
                        }
                    }
                }
                else -> {
                    val message = (target as? com.tabletaide.ide.data.UnsupportedCloneTarget)
                        ?.userMessage
                        ?: "Clone target is not supported."
                    _cloneUiState.value = GitCloneUiState(errorMessage = message)
                }
            }
        }
    }

    fun persistDraftIfPossible() {
        val uri = workspace.rootTreeUriOrNull()?.toString() ?: return
        sessionStore.saveSnapshot(
            PersistedEditorSnapshot(
                workspaceUri = uri,
                selectedIndex = _selectedTabIndex.value.coerceAtLeast(0),
                tabs = _tabs.value.map {
                    PersistedTab(
                        path = it.path,
                        fileName = it.fileName,
                        content = it.content,
                        lastPersisted = it.lastPersisted,
                        scrollPx = it.scrollPx,
                        selectionStart = it.selectionStart,
                        selectionEnd = it.selectionEnd,
                    )
                },
            ),
        )
    }

    /** All files access is granted in system settings, so re-check when the user comes back. */
    fun onAppResumed() {
        if (!workspace.hasRoot()) return
        if (hasAllFilesAccess() != commandRunner.uiState.value.available && !commandRunner.uiState.value.busy) {
            commandRunner.bindWorkspace(workspace.rootTreeUriOrNull())
        }
        syncWithDisk()
    }

    fun refreshTree() {
        if (!workspace.hasRoot()) {
            resetExplorerTreeModel()
        } else if (_explorerTreeFilterQuery.value.isBlank()) {
            loadExplorerRoot(force = true)
        } else {
            reloadFilteredExplorerRows()
        }
        refreshGitState()
    }

    private fun refreshGitState() {
        gitRefreshJob?.cancel()
        gitRefreshJob = viewModelScope.launch {
            resolveGitSnapshot(refreshUi = true)
        }
    }

    private suspend fun resolveGitSnapshot(
        refreshUi: Boolean,
    ): Pair<GitRepositoryReady, GitStatusSnapshot>? {
        return when (val resolution = gitRepositoryResolver.resolveWorkspace(workspace.rootTreeUriOrNull())) {
            is GitRepositoryReady -> {
                val snapshot = gitStatusService.loadStatus(resolution).getOrElse {
                    gitRepository = null
                    gitSnapshot = null
                    if (refreshUi) {
                        _gitRepoState.value = GitRepoUiState(
                            message = it.message ?: "Git status is unavailable for this workspace.",
                        )
                    }
                    return null
                }
                gitRepository = resolution
                gitSnapshot = snapshot
                if (refreshUi) {
                    val remoteHost = snapshot.upstreamRemoteUrl?.let { url ->
                        GitRemoteSpec.parseHttps(url)?.host
                    }
                    val hasSavedAuth = remoteHost?.let { gitAuthStore.load(it) != null } ?: false
                    _gitRepoState.value = GitRepoUiState.fromSnapshot(snapshot, hasSavedAuth)
                }
                resolution to snapshot
            }
            else -> {
                gitRepository = null
                gitSnapshot = null
                if (refreshUi) {
                    val message = (resolution as? com.tabletaide.ide.data.GitRepositoryUnavailable)
                        ?.userMessage
                        ?: "Open a git repository root to use commit and push."
                    _gitRepoState.value = GitRepoUiState(message = message)
                }
                null
            }
        }
    }

    private fun preferredIdentity(snapshot: GitStatusSnapshot): GitIdentity {
        val stored = gitIdentityStore.load()
        return GitIdentity(
            name = snapshot.identity.name.ifBlank { stored.name },
            email = snapshot.identity.email.ifBlank { stored.email },
        )
    }

    fun pullTrackedBranch() {
        if (_gitCommitDialogState.value.busy) return
        viewModelScope.launch {
            val state = resolveGitSnapshot(refreshUi = true) ?: run {
                _gitCommitDialogState.update {
                    it.copy(errorMessage = _gitRepoState.value.message)
                }
                return@launch
            }
            val (repository, snapshot) = state
            if (!snapshot.hasTrackedUpstream) {
                _gitCommitDialogState.update {
                    it.copy(errorMessage = "Current branch has no tracked upstream yet.")
                }
                return@launch
            }
            if (!_gitRepoState.value.hasSavedAuth) {
                showGitAuthDialog(_gitRepoState.value.remoteHost)
                _gitCommitDialogState.update {
                    it.copy(errorMessage = "Save git credentials before pulling.")
                }
                return@launch
            }
            _gitCommitDialogState.update {
                it.copy(busy = true, progressMessage = "Pulling…", errorMessage = null)
            }
            pullTrackedBranch(repository, snapshot).fold(
                onSuccess = {
                    resolveGitSnapshot(refreshUi = true)
                    _gitCommitDialogState.update { dialog ->
                        dialog.copy(busy = false, progressMessage = null, errorMessage = null)
                    }
                    _status.value = it.message
                },
                onFailure = {
                    resolveGitSnapshot(refreshUi = true)
                    _gitCommitDialogState.update { dialog ->
                        dialog.copy(
                            busy = false,
                            progressMessage = null,
                            errorMessage = it.message ?: "Pull failed.",
                        )
                    }
                },
            )
        }
    }

    private suspend fun pullTrackedBranch(
        repository: GitRepositoryReady,
        snapshot: GitStatusSnapshot,
    ) = gitPullService.pull(
        request = GitPullRequest(
            repository = repository,
            branchName = snapshot.branchName,
            upstreamBranch = snapshot.upstreamBranch.orEmpty(),
            remoteName = snapshot.upstreamRemoteName.orEmpty(),
            remoteUrl = snapshot.upstreamRemoteUrl.orEmpty(),
        ),
        onProgress = { progress ->
            _gitCommitDialogState.update { dialog ->
                dialog.copy(busy = true, progressMessage = progress, errorMessage = null)
            }
        },
    )

    private suspend fun pushTrackedBranch(
        repository: GitRepositoryReady,
        snapshot: GitStatusSnapshot,
    ): Result<com.tabletaide.ide.data.GitPushResult> {
        val request = GitPushRequest(
            repository = repository,
            branchName = snapshot.branchName,
            upstreamBranch = snapshot.upstreamBranch.orEmpty(),
            remoteName = snapshot.upstreamRemoteName.orEmpty(),
            remoteUrl = snapshot.upstreamRemoteUrl.orEmpty(),
        )
        val onProgress: (String) -> Unit = { progress ->
            _gitCommitDialogState.update { dialog ->
                dialog.copy(busy = true, progressMessage = progress, errorMessage = null)
            }
        }
        val firstAttempt = gitPushService.push(request, onProgress)
        if (firstAttempt.isSuccess) return firstAttempt
        val errorMessage = firstAttempt.exceptionOrNull()?.message
        if (!GitPushFailures.isNonFastForward(errorMessage)) return firstAttempt
        onProgress("Remote moved ahead — pulling latest changes…")
        val pullResult = pullTrackedBranch(repository, snapshot)
        if (pullResult.isFailure) {
            return Result.failure(
                IllegalStateException(
                    (pullResult.exceptionOrNull()?.message ?: "Pull failed.") +
                        " Push was not retried.",
                ),
            )
        }
        onProgress("Retrying push…")
        return gitPushService.push(request, onProgress)
    }

    private suspend fun openOrSelectRelativePath(path: String, displayNameFallback: String) {
        val existing = _tabs.value.indexOfFirst { it.path == path }
        if (existing >= 0) {
            _selectedTabIndex.value = existing
            expandExplorerAncestors(path)
            refreshExplorerBranchForPath(path)
            return
        }
        workspace.readText(path).fold(
            onSuccess = { text ->
                undoByPath.remove(path)
                redoByPath.remove(path)
                burstJobs.remove(path)?.cancel()
                burstBaselineByPath.remove(path)
                val dn = displayNameFallback.ifBlank { path.substringAfterLast('/') }
                val editorTab = EditorTab(
                    path = path,
                    fileName = dn,
                    content = text,
                    lastPersisted = text,
                )
                _tabs.update { it + editorTab }
                _selectedTabIndex.value = _tabs.value.lastIndex
                _status.value = null
                explorerPins.recordFileOpened(path)
                expandExplorerAncestors(path)
                refreshExplorerBranchForPath(path)
                bumpUndoRedo()
                persistDraftIfPossible()
            },
            onFailure = {
                _status.value = it.message
            },
        )
    }

    private fun expandExplorerAncestors(path: String) {
        var current = path.trim('/').substringBeforeLast('/', "")
        while (current.isNotEmpty()) {
            expandedExplorerDirectories.add(current)
            current = current.substringBeforeLast('/', "")
        }
    }

    fun openOrSelectFile(item: ExplorerItem) {
        if (item.isDirectory) return
        val existing = _tabs.value.indexOfFirst { it.path == item.path }
        if (existing >= 0) {
            selectTab(existing)
            explorerPins.recordFileOpened(item.path)
            expandExplorerAncestors(item.path)
            return
        }
        viewModelScope.launch {
            openOrSelectRelativePath(item.path, item.displayName)
        }
    }

    /** Open a workspace-relative file path from recents/favorites ([TRACE: DOCS/ROADMAP.md] Epic 1.2). */
    fun openExplorerPinnedPath(path: String) {
        viewModelScope.launch {
            val name = path.substringAfterLast('/').ifBlank { path }
            openOrSelectRelativePath(path.trim('/'), name)
        }
    }

    fun toggleExplorerFavorite(path: String) {
        explorerPins.toggleFavorite(path)
    }

    fun toggleFavoriteActiveTab() {
        val path = _tabs.value.getOrNull(_selectedTabIndex.value)?.path ?: return
        explorerPins.toggleFavorite(path)
    }

    fun selectTab(index: Int) {
        if (_tabs.value.isEmpty()) return
        val clamped = index.coerceIn(0, _tabs.value.lastIndex)
        val oldIdx = _selectedTabIndex.value
        if (oldIdx == clamped) return
        _tabs.value.getOrNull(oldIdx)?.let { oldTab ->
            commitPendingBurstImmediately(oldTab.path)
            viewModelScope.launch {
                autosaveTab(oldTab.path)
                persistDraftIfPossible()
            }
        }
        _selectedTabIndex.value = clamped
    }

    /** Save then close ([TRACE: DOCS/ROADMAP.md] dirty tab guard). */
    fun saveDirtyTabThenClose(index: Int, onComplete: () -> Unit = {}) {
        val path = _tabs.value.getOrNull(index)?.path ?: return onComplete()
        viewModelScope.launch {
            if (persistTab(path)) {
                closeTabUnchecked(_tabs.value.indexOfFirst { it.path == path })
                _status.value = "Saved ${path.substringAfterLast('/')}"
            }
            onComplete()
        }
    }

    fun closeTabUnchecked(index: Int) {
        val list = _tabs.value.toMutableList()
        if (index !in list.indices) return
        val removed = list.removeAt(index)
        burstJobs.remove(removed.path)?.cancel()
        burstBaselineByPath.remove(removed.path)
        undoByPath.remove(removed.path)
        redoByPath.remove(removed.path)
        _tabs.value = list
        when {
            list.isEmpty() -> _selectedTabIndex.value = 0
            _selectedTabIndex.value >= list.size -> _selectedTabIndex.value = list.lastIndex.coerceAtLeast(0)
            index < _selectedTabIndex.value -> _selectedTabIndex.update { (it - 1).coerceAtLeast(0) }
        }
        bumpUndoRedo()
        viewModelScope.launch {
            persistDraftIfPossible()
        }
    }

    fun reportEditorScroll(path: String?, scrollPx: Int) {
        if (path.isNullOrBlank()) return
        val idx = _tabs.value.indexOfFirst { it.path == path }
        if (idx < 0) return
        if (_tabs.value[idx].scrollPx == scrollPx) return
        _tabs.update { tabs ->
            tabs.mapIndexed { i, t ->
                if (i == idx) t.copy(scrollPx = scrollPx) else t
            }
        }
    }

    /** [path] pins the edit to its own buffer even if the selected tab changes mid-keystroke. */
    fun onEditorValueChange(path: String, rawText: String, selectionStart: Int, selectionEnd: Int) {
        val idx = _tabs.value.indexOfFirst { it.path == path }
        if (idx !in _tabs.value.indices) return
        val tab = _tabs.value[idx]
        val len = rawText.length
        val ss = selectionStart.coerceIn(0, len)
        val ee = selectionEnd.coerceIn(0, len)
        if (tab.content != rawText) {
            scheduleBurstCommit(tab.path, tab.content)
            _tabs.update { tabs ->
                tabs.mapIndexed { i, t ->
                    if (i == idx) {
                        t.copy(content = rawText, selectionStart = ss, selectionEnd = ee)
                    } else {
                        t
                    }
                }
            }
            return
        }
        if (tab.selectionStart != ss || tab.selectionEnd != ee) {
            _tabs.update { tabs ->
                tabs.mapIndexed { i, t ->
                    if (i == idx) t.copy(selectionStart = ss, selectionEnd = ee) else t
                }
            }
        }
    }

    fun explorerCreateEmptyFile(parentDirRelativeOrEmpty: String, leafName: String) {
        if (!workspace.hasRoot()) return
        viewModelScope.launch {
            workspace.createEmptyFile(parentDirRelativeOrEmpty.trim('/'), leafName).fold(
                onSuccess = { path ->
                    expandExplorerAncestors(path)
                    refreshExplorerBranchForPath(path)
                    openOrSelectRelativePath(path, leafName.trim())
                    persistDraftIfPossible()
                    _status.value = "Created $leafName"
                },
                onFailure = { _status.value = it.message },
            )
        }
    }

    fun explorerCreateFolder(relativeFolderPath: String) {
        if (!workspace.hasRoot()) return
        viewModelScope.launch {
            val targetPath = relativeFolderPath.trim('/')
            workspace.createDirectory(targetPath).fold(
                onSuccess = {
                    expandExplorerAncestors(targetPath)
                    refreshExplorerBranchForPath(targetPath)
                    persistDraftIfPossible()
                    _status.value = "Created folder"
                },
                onFailure = { _status.value = it.message },
            )
        }
    }

    fun explorerRename(item: ExplorerItem, newLeafName: String) {
        if (!workspace.hasRoot()) return
        viewModelScope.launch {
            workspace.renameLeaf(item.path, newLeafName.trim()).fold(
                onSuccess = { newRel ->
                    val nm = newRel.substringAfterLast('/')
                    val oldPath = item.path
                    remapTabs(oldPath, newRel)
                    expandExplorerAncestors(newRel)
                    refreshExplorerBranchForPath(newRel)
                    persistDraftIfPossible()
                    explorerPins.renameTrackedPath(oldPath, newRel)
                    _status.value = "Renamed to $nm"
                },
                onFailure = { _status.value = it.message },
            )
        }
    }

    fun explorerDuplicateFile(item: ExplorerItem) {
        if (!workspace.hasRoot() || item.isDirectory) return
        viewModelScope.launch {
            workspace.duplicateFile(item.path).fold(
                onSuccess = { path ->
                    expandExplorerAncestors(path)
                    refreshExplorerBranchForPath(path)
                    openOrSelectRelativePath(path, path.substringAfterLast('/'))
                    _status.value = "Duplicated"
                },
                onFailure = { _status.value = it.message },
            )
        }
    }

    fun explorerDelete(item: ExplorerItem) {
        if (!workspace.hasRoot()) return
        viewModelScope.launch {
            workspace.deleteNode(item.path).fold(
                onSuccess = {
                    // The user confirmed the delete, so unsaved buffers for it go too.
                    _tabs.value.filter { isSameOrInside(it.path, item.path) }.forEach { tab ->
                        closeTabUnchecked(_tabs.value.indexOfFirst { it.path == tab.path })
                    }
                    refreshExplorerBranchForPath(item.path)
                    persistDraftIfPossible()
                    explorerPins.removeTrackedPath(item.path, item.isDirectory)
                    _status.value = "Deleted ${item.displayName}"
                },
                onFailure = { _status.value = it.message },
            )
        }
    }

    fun saveCurrentFile() {
        val tab = _tabs.value.getOrNull(_selectedTabIndex.value) ?: run {
            _status.value = "No file open"
            return
        }
        viewModelScope.launch {
            if (persistTab(tab.path)) _status.value = "Saved ${tab.fileName}"
            persistDraftIfPossible()
        }
    }

    fun saveAllDirtyTabs() {
        viewModelScope.launch {
            val paths = _tabs.value.filter { it.dirty }.map { it.path }
            if (paths.isEmpty()) {
                _status.value = "Nothing to save"
                return@launch
            }
            if (paths.count { persistTab(it) } == paths.size) {
                _status.value = "Saved ${paths.size} file(s)"
            }
            persistDraftIfPossible()
        }
    }

    /**
     * Writes one buffer. Only the text that reached the disk is marked saved: keystrokes typed while
     * the write was running stay dirty, and tabs are found by path because indices can shift.
     */
    private suspend fun persistTab(path: String): Boolean {
        commitPendingBurstImmediately(path)
        val tab = _tabs.value.firstOrNull { it.path == path } ?: return false
        val written = tab.content
        // Something else may have changed the file since we read it. Never overwrite that silently;
        // once the tab is marked as conflicted, saving again is the user's decision to keep theirs.
        val disk = workspace.readText(path).getOrNull()
        when (saveDecision(disk, written, tab.lastPersisted, tab.conflicted)) {
            SaveDecision.Reload -> {
                reloadTab(path)
                return true
            }
            SaveDecision.Conflict -> {
                markConflicted(path)
                return false
            }
            SaveDecision.AlreadySaved -> {
                updateTab(path) { it.copy(lastPersisted = written, conflicted = false) }
                return true
            }
            SaveDecision.Write -> Unit
        }
        return workspace.writeText(path, written, fromEditor = true).fold(
            onSuccess = {
                updateTab(path) { it.copy(lastPersisted = written, conflicted = false) }
                true
            },
            onFailure = {
                _status.value = "Could not save ${tab.fileName}: ${it.message ?: "unknown error"}"
                false
            },
        )
    }

    private suspend fun autosaveTab(path: String) {
        val tab = _tabs.value.firstOrNull { it.path == path } ?: return
        if (tab.dirty && !tab.conflicted) persistTab(path)
    }

    /** Saves every buffer that is safe to save, e.g. before the agent reads the files. */
    suspend fun flushDirtyTabs() {
        _tabs.value.filter { it.dirty }.forEach { autosaveTab(it.path) }
        persistDraftIfPossible()
    }

    private fun bumpUndoRedo() {
        _undoRedoEpoch.update { it + 1 }
    }

    private fun scheduleBurstCommit(path: String, contentBeforeStroke: String) {
        if (!burstBaselineByPath.containsKey(path)) {
            burstBaselineByPath[path] = contentBeforeStroke
        }
        burstJobs[path]?.cancel()
        burstJobs[path] = viewModelScope.launch {
            delay(UndoDebounceMs)
            commitPendingBurstImmediately(path)
        }
    }

    private fun commitPendingBurstImmediately(path: String) {
        burstJobs.remove(path)?.cancel()
        val baseline = burstBaselineByPath.remove(path) ?: return
        val tab = _tabs.value.firstOrNull { it.path == path } ?: return
        if (baseline == tab.content) return
        val stack = undoByPath.getOrPut(path) { ArrayDeque() }
        stack.addLast(baseline)
        val cap = undoCapForPath(path)
        while (stack.size > cap) stack.removeFirst()
        redoByPath[path]?.clear()
        bumpUndoRedo()
    }

    private fun undoCapForPath(path: String): Int {
        val tab = _tabs.value.firstOrNull { it.path == path } ?: return MaxUndoSteps
        val lines = tab.content.count { it == '\n' } + 1
        return if (tab.content.length >= IdeConstants.LARGE_FILE_CHAR_THRESHOLD ||
            lines >= IdeConstants.LARGE_FILE_LINE_SOFT_THRESHOLD
        ) {
            MaxUndoStepsLargeBuffer
        } else {
            MaxUndoSteps
        }
    }

    private fun remapEditorStacks(oldPath: String, newPath: String) {
        if (oldPath == newPath) return
        burstJobs.remove(oldPath)?.cancel()
        burstBaselineByPath.remove(oldPath)?.let { burstBaselineByPath[newPath] = it }
        undoByPath[newPath] = undoByPath.remove(oldPath) ?: ArrayDeque()
        redoByPath[newPath] = redoByPath.remove(oldPath) ?: ArrayDeque()
        bumpUndoRedo()
    }

    private fun reloadTab(path: String) {
        viewModelScope.launch {
            // Failing here just means the file is gone; the open buffer is still useful.
            val text = workspace.readText(path).getOrNull() ?: return@launch
            updateTab(path) { tab ->
                if (tab.dirty || tab.content == text) {
                    tab
                } else {
                    tab.copy(
                        content = text,
                        lastPersisted = text,
                        selectionStart = tab.selectionStart.coerceAtMost(text.length),
                        selectionEnd = tab.selectionEnd.coerceAtMost(text.length),
                        revision = tab.revision + 1,
                    )
                }
            }
        }
    }

    private fun _hasPersistPermission(uriStr: String): Boolean {
        return appContext.contentResolver.persistedUriPermissions.any {
            it.uri?.toString() == uriStr && it.isReadPermission && it.isWritePermission
        }
    }

    private fun validPersistedWorkspaceUris(): Set<String> {
        return appContext.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.isWritePermission }
            .map { it.uri.toString() }
            .toSet()
    }

    private fun loadThemeMode(): KineticThemeMode {
        val id = uiPrefs.getString(themeModeKey, null)
        return KineticThemeMode.entries.find { it.id == id } ?: KineticThemeMode.DARK
    }
}
