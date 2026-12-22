package com.tabletaide.ide.agent

import org.json.JSONArray
import org.json.JSONObject

/** Collects one streamed reply into history form, keeping blocks in the order they arrived. */
class AssistantReplyBuilder {
    private val content = JSONArray()
    private val pendingText = StringBuilder()

    fun text(delta: String) {
        pendingText.append(delta)
    }

    fun block(block: JSONObject) {
        flushText()
        content.put(block)
    }

    fun toolUse(call: StreamEvent.ToolUseComplete) {
        block(
            JSONObject()
                .put("type", "tool_use")
                .put("id", call.id)
                .put("name", call.name)
                .put("input", call.input)
                .apply { call.signature?.let { put(GeminiMessageCodec.SIGNATURE_FIELD, it) } },
        )
    }

    /** Null when the reply has nothing worth replaying (empty, or reasoning alone). */
    fun build(): JSONObject? {
        flushText()
        val hasOutput = (0 until content.length()).any {
            content.getJSONObject(it).optString("type") in setOf("text", "tool_use")
        }
        return if (hasOutput) JSONObject().put("role", "assistant").put("content", content) else null
    }

    private fun flushText() {
        if (pendingText.isNotBlank()) {
            content.put(JSONObject().put("type", "text").put("text", pendingText.toString()))
        }
        pendingText.clear()
    }
}
