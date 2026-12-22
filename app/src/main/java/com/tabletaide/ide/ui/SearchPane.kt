package com.tabletaide.ide.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tabletaide.ide.data.SearchHit
import com.tabletaide.ide.data.WorkspaceSearch
import com.tabletaide.ide.data.WorkspaceSearchState
import com.tabletaide.ide.ui.theme.KineticColors

@Composable
fun SearchPane(
    state: WorkspaceSearchState,
    onQueryChange: (String) -> Unit,
    onOpenHit: (SearchHit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val byFile = remember(state.hits) { state.hits.groupBy { it.path } }
    Column(modifier.padding(vertical = 8.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search in files", fontSize = 13.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).focusRequester(focus),
        )
        if (state.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(10.dp))
        val summary = when {
            !state.completed -> null
            state.hits.isEmpty() -> "No matches"
            state.capped -> "First ${WorkspaceSearch.MAX_HITS} matches"
            else -> "${state.hits.size} matches in ${byFile.size} files"
        }
        summary?.let {
            Text(
                it,
                fontSize = 12.sp,
                color = KineticColors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            byFile.forEach { (path, hits) ->
                item(key = "file:$path") {
                    Text(
                        path,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = KineticColors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp),
                    )
                }
                items(hits, key = { "$path:${it.line}" }) { hit ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenHit(hit) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "${hit.line}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = KineticColors.outline,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            hit.preview,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = KineticColors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
