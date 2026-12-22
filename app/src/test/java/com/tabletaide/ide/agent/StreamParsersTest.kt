package com.tabletaide.ide.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamParsersTest {
    private fun SseParser.feed(vararg data: String) = data.flatMap { onData(it) } + onEnd()

    @Test
    fun anthropic_toolCallWithoutArguments_isStillDelivered() {
        val events = AnthropicStreamParser("m").feed(
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"t1","name":"list_files","input":{}}}""",
            """{"type":"content_block_stop","index":0}""",
        )
        val call = events.single() as StreamEvent.ToolUseComplete
        assertEquals("list_files", call.name)
        assertEquals(0, call.input.length())
        assertNull(call.inputError)
    }

    @Test
    fun anthropic_joinsFragmentedArguments_andFlagsCutOffOnes() {
        val start = """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"t","name":"read_file"}}"""
        fun delta(json: String) = JSONObject().put("type", "content_block_delta").put("index", 1)
            .put("delta", JSONObject().put("type", "input_json_delta").put("partial_json", json)).toString()
        val stop = """{"type":"content_block_stop","index":1}"""

        val ok = AnthropicStreamParser("m").feed(start, delta("{\"pa"), delta("th\":\"a.kt\"}"), stop)
        assertEquals("a.kt", (ok.single() as StreamEvent.ToolUseComplete).input.getString("path"))

        val cut = AnthropicStreamParser("m").feed(start, delta("{\"pa"), stop)
        assertNotNull((cut.single() as StreamEvent.ToolUseComplete).inputError)
    }

    @Test
    fun anthropic_keepsThinkingSignature_andReportsTruncation() {
        val events = AnthropicStreamParser("m1").feed(
            """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hm"}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}""",
        )
        val block = (events[0] as StreamEvent.ReasoningBlock).block
        assertEquals("hm", block.getString("thinking"))
        assertEquals("sig", block.getString("signature"))
        assertEquals(StreamEvent.Truncated, events[1])
    }

    @Test
    fun openAi_ignoresJsonNullContent_andJoinsParallelCalls() {
        val events = OpenAiStreamParser().feed(
            """{"choices":[{"delta":{"role":"assistant","content":null}}]}""",
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"a","function":{"name":"read_file","arguments":"{\"path\":"}},{"index":1,"id":"b","function":{"name":"list_files","arguments":""}}]}}]}""",
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"x\"}"}}]},"finish_reason":"tool_calls"}]}""",
        )
        assertEquals(2, events.size)
        assertEquals("x", (events[0] as StreamEvent.ToolUseComplete).input.getString("path"))
        assertEquals("b", (events[1] as StreamEvent.ToolUseComplete).id)
    }

    @Test
    fun gemini_readsEveryPartOfAChunk_andSkipsThoughts() {
        val events = GeminiStreamParser().feed(
            """{"candidates":[{"content":{"parts":[{"text":"secret","thought":true},{"text":"hi"},{"functionCall":{"name":"a","args":{}},"thoughtSignature":"s"},{"functionCall":{"name":"b"}}]},"finishReason":"STOP"}]}""",
        )
        assertEquals(StreamEvent.TextDelta("hi"), events[0])
        assertEquals("s", (events[1] as StreamEvent.ToolUseComplete).signature)
        assertEquals("b", (events[2] as StreamEvent.ToolUseComplete).name)
        assertEquals(3, events.size)
    }

    @Test
    fun openAiRequest_usesTheTokenFieldEachProviderAccepts() {
        fun body(endpoint: OpenAiChatEndpoint) =
            OpenAiChatStreamEngine.buildRequestBody(endpoint, "m", "s", JSONArray(), null, 10)
        assertTrue(body(OpenAiChatEndpoint.OPENAI).has("max_completion_tokens"))
        assertFalse(body(OpenAiChatEndpoint.OPENAI).has("max_tokens"))
        assertTrue(body(OpenAiChatEndpoint.GROK).has("max_tokens"))
    }

    @Test
    fun anthropicCodec_stripsBookkeeping_andForeignReasoning() {
        val history = JSONArray().put(
            JSONObject().put("role", "assistant").put(
                "content",
                JSONArray()
                    .put(JSONObject("""{"type":"thinking","thinking":"a","signature":"s","_model":"old"}"""))
                    .put(JSONObject("""{"type":"tool_use","id":"call:1","name":"n","input":{},"_gemini_signature":"g"}""")),
            ),
        ).put(
            JSONObject().put("role", "user").put(
                "content",
                JSONArray().put(
                    JSONObject("""{"type":"tool_result","tool_use_id":"call:1","tool_name":"n","content":"ok"}"""),
                ),
            ),
        )
        val out = AnthropicMessageCodec.convertMessages(history, "new")
        val use = out.getJSONObject(0).getJSONArray("content")
        assertEquals(1, use.length())
        assertEquals(setOf("type", "id", "name", "input"), use.getJSONObject(0).keys().asSequence().toSet())
        val result = out.getJSONObject(1).getJSONArray("content").getJSONObject(0)
        assertEquals(setOf("type", "tool_use_id", "content"), result.keys().asSequence().toSet())
        assertEquals(use.getJSONObject(0).getString("id"), result.getString("tool_use_id"))
    }

    @Test
    fun replyBuilder_keepsOrder_andDropsReasoningOnlyReplies() {
        val reply = AssistantReplyBuilder().apply {
            block(JSONObject().put("type", "thinking"))
            text("a")
            text("b")
            toolUse(StreamEvent.ToolUseComplete("1", "n", JSONObject()))
        }.build()!!.getJSONArray("content")
        assertEquals(listOf("thinking", "text", "tool_use"), (0..2).map { reply.getJSONObject(it).getString("type") })
        assertEquals("ab", reply.getJSONObject(1).getString("text"))
        assertNull(AssistantReplyBuilder().apply { block(JSONObject().put("type", "thinking")) }.build())
    }

    @Test
    fun transport_explainsErrors_andBoundsRetries() {
        assertEquals(
            "API key was rejected: bad key",
            SseTransport.httpErrorMessage(401, """{"error":{"message":"bad key"}}"""),
        )
        assertEquals("HTTP 502: oops", SseTransport.httpErrorMessage(502, "oops"))
        assertTrue(SseTransport.isRetryable(529))
        assertFalse(SseTransport.isRetryable(400))
        assertEquals(20_000L, SseTransport.retryDelay("999", 1))
        assertEquals(2_000L, SseTransport.retryDelay(null, 1))
    }

    @Test
    fun sliceForModel_honoursRange_andSaysWhereToContinue() {
        assertEquals("b\nc", ToolRouter.sliceForModel("a\nb\nc\nd", 2, 2))
        val big = "0123456789\n".repeat(200_000)
        val cut = ToolRouter.sliceForModel(big, 1, Int.MAX_VALUE)
        assertTrue(cut.length < big.length)
        assertTrue(cut.contains("continue with start_line="))
    }
}
