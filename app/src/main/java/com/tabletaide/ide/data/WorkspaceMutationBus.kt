package com.tabletaide.ide.data

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface WorkspaceChange {
    val path: String

    /** [fromEditor] marks the editor saving its own buffer, which it must not treat as a conflict. */
    data class Written(override val path: String, val fromEditor: Boolean = false) : WorkspaceChange
    data class Deleted(override val path: String) : WorkspaceChange
    data class Renamed(override val path: String, val newPath: String) : WorkspaceChange
}

@Singleton
class WorkspaceMutationBus @Inject constructor() {
    private val _changes = MutableSharedFlow<WorkspaceChange>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val changes: SharedFlow<WorkspaceChange> = _changes

    fun notify(change: WorkspaceChange) {
        _changes.tryEmit(change)
    }
}
