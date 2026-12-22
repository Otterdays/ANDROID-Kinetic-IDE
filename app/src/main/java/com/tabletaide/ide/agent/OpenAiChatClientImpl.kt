package com.tabletaide.ide.agent

import com.tabletaide.ide.data.LlmProvider
import com.tabletaide.ide.data.LlmProviderStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class OpenAiChatEndpoint(
    val provider: LlmProvider,
    val url: String,
    val missingKeyMessage: String,
) {
    OPENAI(
        provider = LlmProvider.OPENAI,
        url = "https://api.openai.com/v1/chat/completions",
        missingKeyMessage = "Missing OpenAI API key. Add one with the key icon in the agent panel.",
    ),
    GROK(
        provider = LlmProvider.GROK,
        url = "https://api.x.ai/v1/chat/completions",
        missingKeyMessage = "Missing Grok (xAI) API key. Add one with the key icon in the agent panel.",
    ),
    OPENROUTER(
        provider = LlmProvider.OPENROUTER,
        url = "https://openrouter.ai/api/v1/chat/completions",
        missingKeyMessage = "Missing OpenRouter API key. Add one with the key icon in the agent panel.",
    ),
}

@Singleton
class OpenAiClientImpl @Inject constructor(
    private val httpClient: OkHttpClient,
    private val providerStore: LlmProviderStore,
) : LlmClient {
    override fun streamMessage(
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
    ): Flow<StreamEvent> = OpenAiChatStreamEngine.stream(
        httpClient = httpClient,
        endpoint = OpenAiChatEndpoint.OPENAI,
        apiKey = providerStore.resolveApiKey(LlmProvider.OPENAI),
        model = model,
        systemPrompt = systemPrompt,
        messages = messages,
        tools = tools,
        maxTokens = maxTokens,
    )
}

@Singleton
class GrokClientImpl @Inject constructor(
    private val httpClient: OkHttpClient,
    private val providerStore: LlmProviderStore,
) : LlmClient {
    override fun streamMessage(
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
    ): Flow<StreamEvent> = OpenAiChatStreamEngine.stream(
        httpClient = httpClient,
        endpoint = OpenAiChatEndpoint.GROK,
        apiKey = providerStore.resolveApiKey(LlmProvider.GROK),
        model = model,
        systemPrompt = systemPrompt,
        messages = messages,
        tools = tools,
        maxTokens = maxTokens,
    )
}

@Singleton
class OpenRouterClientImpl @Inject constructor(
    private val httpClient: OkHttpClient,
    private val providerStore: LlmProviderStore,
) : LlmClient {
    override fun streamMessage(
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
    ): Flow<StreamEvent> = OpenAiChatStreamEngine.stream(
        httpClient = httpClient,
        endpoint = OpenAiChatEndpoint.OPENROUTER,
        apiKey = providerStore.resolveApiKey(LlmProvider.OPENROUTER),
        model = model,
        systemPrompt = systemPrompt,
        messages = messages,
        tools = tools,
        maxTokens = maxTokens,
        extraHeaders = mapOf(
            "HTTP-Referer" to "https://github.com/Otterdays/Kinetic-IDE",
            "X-OpenRouter-Title" to "Kinetic IDE",
        ),
    )
}

internal object OpenAiChatStreamEngine {

    fun stream(
        httpClient: OkHttpClient,
        endpoint: OpenAiChatEndpoint,
        apiKey: String,
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Flow<StreamEvent> {
        if (apiKey.isBlank()) {
            return flowOf(StreamEvent.Failure(endpoint.missingKeyMessage), StreamEvent.Finished)
        }
        val body = buildRequestBody(endpoint, model, systemPrompt, messages, tools, maxTokens)
        val request = Request.Builder()
            .url(endpoint.url)
            .addHeader("Authorization", "Bearer $apiKey")
            .apply { extraHeaders.forEach { (name, value) -> addHeader(name, value) } }
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        return SseTransport.stream(httpClient, request, OpenAiStreamParser())
    }

    fun buildRequestBody(
        endpoint: OpenAiChatEndpoint,
        model: String,
        systemPrompt: String?,
        messages: JSONArray,
        tools: JSONArray?,
        maxTokens: Int,
    ): JSONObject = JSONObject().apply {
        val all = JSONArray()
        if (!systemPrompt.isNullOrBlank()) {
            all.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        val converted = OpenAiMessageCodec.convertMessages(messages)
        for (i in 0 until converted.length()) all.put(converted.getJSONObject(i))
        put("model", model)
        put("messages", all)
        put("stream", true)
        // OpenAI's reasoning models reject the legacy max_tokens name.
        put(if (endpoint == OpenAiChatEndpoint.OPENAI) "max_completion_tokens" else "max_tokens", maxTokens)
        OpenAiMessageCodec.convertTools(tools)?.let {
            put("tools", it)
            put("tool_choice", "auto")
        }
    }
}

internal class OpenAiStreamParser : SseParser {
    private class ToolBuffer {
        var id: String? = null
        var name: String? = null
        val arguments = StringBuilder()
    }

    private val tools = sortedMapOf<Int, ToolBuffer>()

    override fun onData(data: String): List<StreamEvent> {
        val root = try {
            JSONObject(data)
        } catch (_: Exception) {
            return emptyList()
        }
        root.optJSONObject("error")?.let {
            return listOf(StreamEvent.Failure(it.stringOrNull("message") ?: "The provider reported an error."))
        }
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return emptyList()
        val events = mutableListOf<StreamEvent>()
        val delta = choice.optJSONObject("delta")
        delta?.stringOrNull("content")?.let { events += StreamEvent.TextDelta(it) }
        delta?.stringOrNull("refusal")?.let { events += StreamEvent.TextDelta(it) }
        val calls = delta?.optJSONArray("tool_calls") ?: JSONArray()
        for (i in 0 until calls.length()) {
            val call = calls.optJSONObject(i) ?: continue
            val buffer = tools.getOrPut(call.optInt("index", i)) { ToolBuffer() }
            call.stringOrNull("id")?.let { buffer.id = it }
            val function = call.optJSONObject("function") ?: continue
            function.stringOrNull("name")?.let { buffer.name = it }
            function.stringOrNull("arguments")?.let { buffer.arguments.append(it) }
        }
        when (choice.stringOrNull("finish_reason")) {
            "length" -> events += StreamEvent.Truncated
            "content_filter" -> events += StreamEvent.Failure("The provider's content filter stopped the reply.")
        }
        return events
    }

    /** Arguments arrive in fragments, so calls are only complete once the stream ends. */
    override fun onEnd(): List<StreamEvent> = tools.values.mapNotNull { buffer ->
        val name = buffer.name ?: return@mapNotNull null
        val (input, error) = parseToolArguments(buffer.arguments.toString())
        StreamEvent.ToolUseComplete(
            id = buffer.id ?: "call_${UUID.randomUUID()}",
            name = name,
            input = input,
            inputError = error,
        )
    }.also { tools.clear() }
}
