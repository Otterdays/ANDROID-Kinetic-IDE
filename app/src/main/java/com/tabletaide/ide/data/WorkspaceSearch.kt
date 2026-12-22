package com.tabletaide.ide.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class SearchHit(val path: String, val line: Int, val preview: String)

data class WorkspaceSearchState(
    val query: String = "",
    val searching: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    val capped: Boolean = false,
    val completed: Boolean = false,
)

@Singleton
class WorkspaceSearch @Inject constructor(private val workspace: WorkspaceRepository) {
    /** Case-insensitive plain-text search. Returns hits and whether the cap was reached. */
    suspend fun search(query: String): Pair<List<SearchHit>, Boolean> = withContext(Dispatchers.IO) {
        val hits = mutableListOf<SearchHit>()
        for (row in workspace.listTreeRows()) {
            ensureActive()
            if (row.isDirectory || isBinaryName(row.displayName)) continue
            val text = workspace.readText(row.path).getOrNull() ?: continue
            if ('\u0000' in text.take(1_000)) continue
            hits += matchLines(row.path, text, query)
            if (hits.size >= MAX_HITS) return@withContext hits.take(MAX_HITS) to true
        }
        hits to false
    }

    companion object {
        const val MAX_HITS = 300
        private val binaryExtensions = setOf(
            "png", "jpg", "jpeg", "gif", "webp", "ico", "pdf", "zip", "jar", "apk", "aab", "so",
            "class", "dex", "mp3", "mp4", "ogg", "wav", "ttf", "otf", "woff", "woff2", "keystore",
        )

        fun isBinaryName(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in binaryExtensions

        fun matchLines(path: String, text: String, query: String): List<SearchHit> =
            text.lineSequence().mapIndexedNotNull { index, line ->
                if (line.contains(query, ignoreCase = true)) {
                    SearchHit(path, index + 1, line.trim().take(200))
                } else {
                    null
                }
            }.take(MAX_HITS).toList()
    }
}
