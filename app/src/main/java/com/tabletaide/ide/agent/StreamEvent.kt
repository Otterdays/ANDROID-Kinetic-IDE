package com.tabletaide.ide.agent

import org.json.JSONObject

sealed interface StreamEvent {
    data class TextDelta(val text: String) : StreamEvent

    /**
     * A finished tool call. [inputError] is set when the arguments were not valid JSON; the call
     * must then be answered with an error instead of being executed.
     * [signature] is Gemini's opaque `thoughtSignature`, which has to be echoed back.
     */
    data class ToolUseComplete(
        val id: String,
        val name: String,
        val input: JSONObject,
        val inputError: String? = null,
        val signature: String? = null,
    ) : StreamEvent

    /** Provider-owned reasoning block that must be replayed verbatim in later requests. */
    data class ReasoningBlock(val block: JSONObject) : StreamEvent

    /** The response hit the output-token limit, so the last block may be incomplete. */
    data object Truncated : StreamEvent
    data object Finished : StreamEvent
    data class Failure(val message: String) : StreamEvent
}
