package com.tabletaide.ide.agent

import com.tabletaide.ide.data.LlmProvider
import com.tabletaide.ide.data.LlmProviderStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

interface LlmClient {
    fun streamMessage(
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
    ): Flow<StreamEvent>
}

internal val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

@Singleton
class AnthropicClientImpl @Inject constructor(
    private val httpClient: OkHttpClient,
    private val providerStore: LlmProviderStore,
) : LlmClient {

    override fun streamMessage(
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
    ): Flow<StreamEvent> {
        val key = providerStore.resolveApiKey(LlmProvider.ANTHROPIC)
        if (key.isBlank()) {
            return flowOf(
                StreamEvent.Failure("Missing Anthropic API key. Add one with the key icon in the agent panel."),
                StreamEvent.Finished,
            )
        }
        val body = JSONObject().apply {
            put("model", model)
            put("max_tokens", maxTokens)
            put("stream", true)
            // Agent turns resend the whole history; caching the prefix makes that cheap.
            put("cache_control", JSONObject().put("type", "ephemeral"))
            put("messages", AnthropicMessageCodec.convertMessages(messages, model))
            if (!systemPrompt.isNullOrBlank()) put("system", systemPrompt)
            if (tools != null && tools.length() > 0) put("tools", tools)
        }
        val request = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", key)
            .addHeader("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        return SseTransport.stream(httpClient, request, AnthropicStreamParser(model))
    }
}

internal class AnthropicStreamParser(private val model: String) : SseParser {
    private class Block(val start: JSONObject) {
        val json = StringBuilder()
        val thinking = StringBuilder()
        var signature = ""
    }

    private val blocks = mutableMapOf<Int, Block>()

    override fun onData(data: String): List<StreamEvent> {
        val root = try {
            JSONObject(data)
        } catch (_: Exception) {
            return emptyList()
        }
        val index = root.optInt("index", -1)
        return when (root.optString("type")) {
            "content_block_start" -> {
                val start = root.optJSONObject("content_block") ?: return emptyList()
                blocks[index] = Block(start)
                emptyList()
            }
            "content_block_delta" -> onDelta(index, root.optJSONObject("delta") ?: return emptyList())
            "content_block_stop" -> listOfNotNull(blocks.remove(index)?.let(::finish))
            "message_delta" -> onStopReason(root.optJSONObject("delta"))
            "error" -> listOf(
                StreamEvent.Failure(
                    root.optJSONObject("error")?.stringOrNull("message") ?: "The API reported an error.",
                ),
            )
            else -> emptyList()
        }
    }

    private fun onDelta(index: Int, delta: JSONObject): List<StreamEvent> {
        val block = blocks[index]
        when (delta.optString("type")) {
            "text_delta" -> delta.stringOrNull("text")?.let { return listOf(StreamEvent.TextDelta(it)) }
            "input_json_delta" -> block?.json?.append(delta.optString("partial_json"))
            "thinking_delta" -> block?.thinking?.append(delta.optString("thinking"))
            "signature_delta" -> block?.let { it.signature += delta.optString("signature") }
        }
        return emptyList()
    }

    private fun finish(block: Block): StreamEvent? = when (block.start.optString("type")) {
        "tool_use" -> {
            val (input, error) = parseToolArguments(block.json.toString())
            StreamEvent.ToolUseComplete(
                id = block.start.optString("id"),
                name = block.start.optString("name"),
                input = input,
                inputError = error,
            )
        }
        "thinking" -> StreamEvent.ReasoningBlock(
            JSONObject()
                .put("type", "thinking")
                .put("thinking", block.thinking.toString())
                .put("signature", block.signature)
                .put(AnthropicMessageCodec.MODEL_FIELD, model),
        )
        "redacted_thinking" -> StreamEvent.ReasoningBlock(
            JSONObject()
                .put("type", "redacted_thinking")
                .put("data", block.start.optString("data"))
                .put(AnthropicMessageCodec.MODEL_FIELD, model),
        )
        else -> null
    }

    private fun onStopReason(delta: JSONObject?): List<StreamEvent> = when (delta?.stringOrNull("stop_reason")) {
        "max_tokens", "model_context_window_exceeded" -> listOf(StreamEvent.Truncated)
        "refusal" -> listOf(
            StreamEvent.Failure(
                delta.optJSONObject("stop_details")?.stringOrNull("explanation")
                    ?: "Claude declined this request.",
            ),
        )
        else -> emptyList()
    }
}
