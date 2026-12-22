package com.tabletaide.ide.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderModelParsersTest {
    private fun list(vararg ids: String) =
        ids.withIndex().joinToString(",", "{\"data\":[", "]}") { (i, id) -> "{\"id\":\"$id\",\"created\":$i}" }

    @Test
    fun openAi_keepsOnlyChatModels_newestFirst() {
        val json = list("gpt-4o", "text-embedding-3-large", "gpt-4o-audio-preview", "o4-mini", "whisper-1", "gpt-5")
        assertEquals(listOf("gpt-5", "o4-mini", "gpt-4o"), ProviderModelParsers.parseOpenAi(json).map { it.id })
    }

    @Test
    fun anthropic_usesDisplayName() {
        val model = ProviderModelParsers
            .parseAnthropic("""{"data":[{"id":"claude-x","display_name":"Claude X"}]}""").single()
        assertEquals("Claude X", model.displayName)
        assertEquals(LlmProvider.ANTHROPIC, model.provider)
    }

    @Test
    fun grok_dropsImageModels() {
        assertEquals(listOf("grok-4"), ProviderModelParsers.parseGrok(list("grok-4", "grok-2-image")).map { it.id })
    }

    @Test
    fun search_matchesIgnoringCase_withOneBasedLines() {
        val hits = WorkspaceSearch.matchLines("a.kt", "one\n  Two\nthree two", "two")
        assertEquals(listOf(2, 3), hits.map { it.line })
        assertEquals("Two", hits.first().preview)
        assertTrue(WorkspaceSearch.isBinaryName("LOGO.PNG"))
    }
}
