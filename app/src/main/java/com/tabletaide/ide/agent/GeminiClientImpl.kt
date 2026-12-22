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

@Singleton
class GeminiClientImpl @Inject constructor(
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
        val key = providerStore.resolveApiKey(LlmProvider.GEMINI)
        if (key.isBlank()) {
            return flowOf(
                StreamEvent.Failure("Missing Gemini API key. Add one with the key icon in the agent panel."),
                StreamEvent.Finished,
            )
        }
        val body = buildRequestBody(systemPrompt, messages, tools, maxTokens)
        val request = Request.Builder()
            // Without alt=sse this endpoint returns one pretty-printed JSON array, not a stream.
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse")
            .addHeader("x-goog-api-key", key)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        return SseTransport.stream(httpClient, request, GeminiStreamParser())
    }

    internal companion object {
        fun buildRequestBody(
            systemPrompt: String?,
            messages: JSONArray,
            tools: JSONArray?,
            maxTokens: Int,
        ): JSONObject = JSONObject().apply {
            put("contents", GeminiMessageCodec.convertMessages(messages))
            if (!systemPrompt.isNullOrBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))),
                )
            }
            if (tools != null && tools.length() > 0) {
                val declarations = JSONArray()
                for (i in 0 until tools.length()) {
                    val tool = tools.getJSONObject(i)
                    declarations.put(
                        JSONObject()
                            .put("name", tool.optString("name"))
                            .put("description", tool.optString("description"))
                            .put("parameters", tool.optJSONObject("input_schema") ?: JSONObject()),
                    )
                }
                put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
            }
            put("generationConfig", JSONObject().put("maxOutputTokens", maxTokens))
        }
    }
}

internal class GeminiStreamParser : SseParser {
    override fun onData(data: String): List<StreamEvent> {
        val root = try {
            JSONObject(data)
        } catch (_: Exception) {
            return emptyList()
        }
        root.optJSONObject("error")?.let {
            return listOf(StreamEvent.Failure(it.stringOrNull("message") ?: "Gemini reported an error."))
        }
        root.optJSONObject("promptFeedback")?.stringOrNull("blockReason")?.let {
            return listOf(StreamEvent.Failure("Gemini blocked the prompt ($it)."))
        }
        val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return emptyList()
        val events = mutableListOf<StreamEvent>()
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        // One chunk can hold text and several parallel function calls.
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought")) continue
            part.stringOrNull("text")?.let { events += StreamEvent.TextDelta(it) }
            part.optJSONObject("functionCall")?.let { call ->
                events += StreamEvent.ToolUseComplete(
                    id = call.stringOrNull("id") ?: "call_${UUID.randomUUID()}",
                    name = call.optString("name"),
                    input = call.optJSONObject("args") ?: JSONObject(),
                    signature = part.stringOrNull("thoughtSignature"),
                )
            }
        }
        when (val reason = candidate.stringOrNull("finishReason")) {
            null, "STOP", "FINISH_REASON_UNSPECIFIED" -> Unit
            "MAX_TOKENS" -> events += StreamEvent.Truncated
            else -> events += StreamEvent.Failure("Gemini stopped early ($reason).")
        }
        return events
    }
}
