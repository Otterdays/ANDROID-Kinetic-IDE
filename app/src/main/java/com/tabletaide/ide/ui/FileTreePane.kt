package com.tabletaide.ide.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tabletaide.ide.ui.theme.KineticColors

@OptIn(ExperimentalFoundationApi::class)
@Suppress("LongMethod")
@Composable
fun FileTreePane(
    rows: List<ExplorerVisibleRow>,
    treeLoading: Boolean,
    treeEmptyMessage: String?,
    filterActive: Boolean,
    treeFilterQuery: String,
    onTreeFilterQueryChange: (String) -> Unit,
    selectedPath: String?,
    favoritePaths: List<String>,
    recentPaths: List<String>,
    hasWorkspaceRoot: Boolean,
    onOpenWorkspace: () -> Unit,
    onSelectFile: (ExplorerItem) -> Unit,
    onToggleDirectory: (String) -> Unit,
    onOpenPinnedPath: (String) -> Unit,
    onToggleFavoritePath: (String) -> Unit,
    onCreateFile: (parentDirRelativeOrEmpty: String, leafName: String) -> Unit,
    onCreateFolderRelative: (relativeFolderPathTrimmed: String) -> Unit,
    onRename: (ExplorerItem, newLeafName: String) -> Unit,
    onDuplicate: (ExplorerItem) -> Unit,
    onDelete: (ExplorerItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuRow by remember { mutableStateOf<ExplorerItem?>(null) }
    var renameTarget by remember { mutableStateOf<ExplorerItem?>(null) }
    var deleteTarget by remember { mutableStateOf<ExplorerItem?>(null) }
    var createFileParent by remember { mutableStateOf<String?>(null) }

    val favShown = remember(favoritePaths) { favoritePaths.take(12) }
    val favSet = remember(favoritePaths) { favoritePaths.toSet() }
    val recentShown = remember(recentPaths, favSet) {
        recentPaths.asSequence().filterNot { it in favSet }.take(5).toList()
    }

    /** Parent directory relative path trimmed, or blank for root (`null` means no dialog showing). */
    var newFolderParent by remember { mutableStateOf<String?>(null) }

    renameTarget?.let { row ->
        NameDialog("Rename", "Rename", row.displayName, onDismiss = { renameTarget = null }) { onRename(row, it) }
    }

    deleteTarget?.let { row ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete permanently?") },
            text = { Text(row.path) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(row)
                        deleteTarget = null
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }

    createFileParent?.let { parent ->
        NameDialog("New file", "Create", onDismiss = { createFileParent = null }) { onCreateFile(parent, it) }
    }

    newFolderParent?.let { parent ->
        NameDialog("New folder", "Create", onDismiss = { newFolderParent = null }) {
            onCreateFolderRelative("$parent/$it".trim('/'))
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = "EXPLORER",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            color = KineticColors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
        OutlinedTextField(
            value = treeFilterQuery,
            onValueChange = onTreeFilterQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 2.dp),
            placeholder = { Text("Filter tree…", fontSize = 12.sp) },
            singleLine = true,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            TextButton(
                enabled = hasWorkspaceRoot,
                onClick = { createFileParent = "" },
            ) {
                Text("New file")
            }
            TextButton(
                enabled = hasWorkspaceRoot,
                onClick = { newFolderParent = "" },
            ) {
                Text("New folder")
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenWorkspace) {
                Icon(
                    Icons.Default.FolderOpen,
                    contentDescription = "Open another folder",
                    tint = KineticColors.primary,
                )
            }
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (hasWorkspaceRoot && favShown.isNotEmpty()) {
                item(key = "hdr_starred", contentType = "pin_header") {
                    Text(
                        text = "STARRED",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        color = KineticColors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                }
                items(
                    items = favShown,
                    key = { "fav:$it" },
                    contentType = { "pin_row" },
                ) { path ->
                    PinPathRow(
                        path = path,
                        selected = path == selectedPath,
                        icon = Icons.Default.Star,
                        onOpen = { onOpenPinnedPath(path) },
                    )
                }
            }
            if (hasWorkspaceRoot && recentShown.isNotEmpty()) {
                item(key = "hdr_recent", contentType = "pin_header") {
                    Text(
                        text = "RECENT",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        color = KineticColors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                }
                items(
                    items = recentShown,
                    key = { "rec:$it" },
                    contentType = { "pin_row" },
                ) { path ->
                    PinPathRow(
                        path = path,
                        selected = path == selectedPath,
                        icon = Icons.Default.History,
                        onOpen = { onOpenPinnedPath(path) },
                    )
                }
            }
            if (hasWorkspaceRoot && (favShown.isNotEmpty() || recentShown.isNotEmpty())) {
                item(key = "pins_divider", contentType = "pin_divider") {
                    HorizontalDivider(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                    )
                }
            }
            items(
                items = rows,
                key = { it.item.path },
                contentType = { "tree_row" },
            ) { visibleRow ->
                val item = visibleRow.item
                val menuOpen = menuRow?.path == item.path
                Box(Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    when {
                                        item.isDirectory && visibleRow.canExpand && !filterActive -> {
                                            onToggleDirectory(item.path)
                                        }
                                        !item.isDirectory -> onSelectFile(item)
                                    }
                                },
                                onLongClick = { menuRow = item },
                            )
                            .padding(
                                start = (10 + item.depth * 10).dp,
                                end = 4.dp,
                            ),
                    ) {
                        if (item.isDirectory && visibleRow.canExpand) {
                            Icon(
                                imageVector = if (visibleRow.expanded) {
                                    Icons.Filled.KeyboardArrowDown
                                } else {
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight
                                },
                                contentDescription = null,
                                tint = KineticColors.onSurfaceVariant.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Box(Modifier.size(18.dp))
                        }
                        Icon(
                            imageVector = iconForExplorerItem(item),
                            contentDescription = null,
                            tint = if (item.path == selectedPath) KineticColors.primary
                            else KineticColors.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                        Text(
                            text = if (visibleRow.loadingChildren) {
                                "${item.displayName} (loading...)"
                            } else {
                                item.displayName
                            },
                            color = if (item.path == selectedPath) KineticColors.primary
                            else MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        IconButton(onClick = { menuRow = item }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "Actions for ${item.displayName}",
                                tint = KineticColors.outline,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuRow = null },
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        if (item.isDirectory) {
                            DropdownMenuItem(
                                text = { Text("New file here") },
                                onClick = {
                                    menuRow = null
                                    createFileParent = item.path
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("New subfolder…") },
                                onClick = {
                                    menuRow = null
                                    newFolderParent = item.path
                                },
                            )
                        }
                        if (!item.isDirectory) {
                            val isFav = favoritePaths.contains(item.path)
                            DropdownMenuItem(
                                text = {
                                    Text(if (isFav) "Remove favorite" else "Add favorite")
                                },
                                onClick = {
                                    menuRow = null
                                    onToggleFavoritePath(item.path)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Duplicate") },
                                onClick = {
                                    menuRow = null
                                    onDuplicate(item)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            onClick = {
                                menuRow = null
                                renameTarget = item
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            onClick = {
                                menuRow = null
                                deleteTarget = item
                            },
                        )
                    }
                }
            }
            if (rows.isEmpty()) {
                val message = when {
                    treeLoading -> "Loading tree…"
                    treeEmptyMessage != null -> treeEmptyMessage
                    else -> null
                }
                if (message != null) {
                    item(key = "tree_empty_state", contentType = "tree_empty") {
                        Text(
                            text = message,
                            color = KineticColors.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    action: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    // Preselect the part before the extension, which is what people usually change.
    var draft by remember {
        val stem = initial.lastIndexOf('.').let { if (it > 0) it else initial.length }
        mutableStateOf(TextFieldValue(initial, TextRange(0, stem)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val name = draft.text.trim()
    val submit = {
        if (name.isNotEmpty()) {
            onSubmit(name)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = submit, enabled = name.isNotEmpty()) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PinPathRow(
    path: String,
    selected: Boolean,
    icon: ImageVector,
    onOpen: () -> Unit,
) {
    val label = path.substringAfterLast('/').ifBlank { path }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, top = 3.dp, bottom = 3.dp, end = 10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (selected) KineticColors.primary
            else KineticColors.onSurfaceVariant.copy(alpha = 0.85f),
        )
        Text(
            text = label,
            color = if (selected) KineticColors.primary else MaterialTheme.colorScheme.onSurface,
            fontSize = 12.sp,
            maxLines = 1,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}
