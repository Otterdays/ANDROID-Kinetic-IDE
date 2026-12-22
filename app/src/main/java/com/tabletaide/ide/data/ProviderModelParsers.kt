package com.tabletaide.ide.data

import org.json.JSONObject

/** Parsers for the plain `GET /v1/models` endpoints of Anthropic, OpenAI and xAI. */
internal object ProviderModelParsers {
    private val openAiExcluded = listOf(
        "audio", "realtime", "image", "tts", "transcribe", "embedding", "instruct",
        "search", "codex", "-pro", "deep-research", "gpt-3.5", "moderation",
    )
    private val openAiReasoning = Regex("^o\\d.*")
    private val grokExcluded = listOf("image", "imagine", "video", "vision")

    fun parseAnthropic(json: String): List<LlmModelOption> = entries(json).map { item ->
        val id = item.optString("id")
        LlmModelOption(
            id = id,
            displayName = item.optString("display_name").ifBlank { id },
            provider = LlmProvider.ANTHROPIC,
        )
    }

    /** OpenAI lists everything it hosts; keep only models that chat with tools. */
    fun parseOpenAi(json: String): List<LlmModelOption> = entries(json)
        .filter { item ->
            val id = item.optString("id").lowercase()
            (id.startsWith("gpt-") || openAiReasoning.matches(id)) && openAiExcluded.none(id::contains)
        }
        .sortedByDescending { it.optLong("created") }
        .map { option(it, LlmProvider.OPENAI) }

    fun parseGrok(json: String): List<LlmModelOption> = entries(json)
        .filter { item ->
            val id = item.optString("id").lowercase()
            id.startsWith("grok") && grokExcluded.none(id::contains)
        }
        .sortedByDescending { it.optLong("created") }
        .map { option(it, LlmProvider.GROK) }

    fun preferredAnthropicId(models: List<LlmModelOption>): String? =
        (models.firstOrNull { it.id == "claude-opus-5-6" }
            ?: models.firstOrNull { it.id.startsWith("claude-opus") }
            ?: models.firstOrNull())?.id

    private fun option(item: JSONObject, provider: LlmProvider): LlmModelOption {
        val id = item.optString("id")
        return LlmModelOption(id = id, displayName = id, provider = provider)
    }

    private fun entries(json: String): List<JSONObject> {
        val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
        return (0 until data.length())
            .mapNotNull { data.optJSONObject(it) }
            .filter { it.optString("id").isNotBlank() }
    }
}
