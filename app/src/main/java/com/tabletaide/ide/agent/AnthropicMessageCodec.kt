package com.tabletaide.ide.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * Agent history is Anthropic-shaped but carries extra bookkeeping (`tool_name`, Gemini signatures,
 * `_model`). The API rejects unknown fields with a 400, so rebuild each block from a whitelist.
 */
object AnthropicMessageCodec {
    const val MODEL_FIELD = "_model"
    private val invalidIdChars = Regex("[^a-zA-Z0-9_-]")

    fun convertMessages(messages: JSONArray, model: String): JSONArray {
        val out = JSONArray()
        for (i in 0 until messages.length()) {
            val message = messages.getJSONObject(i)
            val content = when (val raw = message.opt("content")) {
                is JSONArray -> convertBlocks(raw, model)
                is String -> raw.takeIf { it.isNotBlank() }
                else -> null
            }
            if (content == null || (content is JSONArray && content.length() == 0)) continue
            out.put(JSONObject().put("role", message.optString("role")).put("content", content))
        }
        return out
    }

    private fun convertBlocks(blocks: JSONArray, model: String): JSONArray {
        val out = JSONArray()
        for (i in 0 until blocks.length()) {
            val block = blocks.getJSONObject(i)
            when (block.optString("type")) {
                "text" -> if (block.optString("text").isNotBlank()) out.put(block.pick("type", "text"))
                "tool_use" -> out.put(
                    block.pick("type", "name", "input").put("id", safeId(block.optString("id"))),
                )
                "tool_result" -> out.put(
                    block.pick("type", "content", "is_error")
                        .put("tool_use_id", safeId(block.optString("tool_use_id"))),
                )
                // Reasoning is only valid for the model that wrote it.
                "thinking" -> if (block.optString(MODEL_FIELD) == model) {
                    out.put(block.pick("type", "thinking", "signature"))
                }
                "redacted_thinking" -> if (block.optString(MODEL_FIELD) == model) {
                    out.put(block.pick("type", "data"))
                }
            }
        }
        return out
    }

    private fun safeId(id: String): String = id.replace(invalidIdChars, "_")

    private fun JSONObject.pick(vararg names: String): JSONObject {
        val out = JSONObject()
        names.forEach { name -> if (has(name)) out.put(name, get(name)) }
        return out
    }
}
