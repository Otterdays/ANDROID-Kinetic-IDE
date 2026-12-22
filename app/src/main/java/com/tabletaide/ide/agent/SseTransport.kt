package com.tabletaide.ide.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Stateful translator from one provider's SSE payloads to [StreamEvent]s. One instance per request. */
internal interface SseParser {
    fun onData(data: String): List<StreamEvent>
    fun onEnd(): List<StreamEvent> = emptyList()
}

internal object SseTransport {
    private const val MAX_ATTEMPTS = 3
    private const val MAX_RETRY_DELAY_MS = 20_000L

    /** Streams [request]. Cancelling the collector aborts the HTTP call immediately. */
    fun stream(client: OkHttpClient, request: Request, parser: SseParser): Flow<StreamEvent> =
        channelFlow {
            var attempt = 1
            while (true) {
                val call = client.newCall(request)
                // execute()/read block their thread; closing the socket is what unblocks them.
                val canceller = launch {
                    try {
                        awaitCancellation()
                    } finally {
                        call.cancel()
                    }
                }
                var retryDelayMs: Long? = null
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            if (isRetryable(response.code) && attempt < MAX_ATTEMPTS) {
                                retryDelayMs = retryDelay(response.header("retry-after"), attempt)
                            } else {
                                val body = response.body?.string().orEmpty()
                                send(StreamEvent.Failure(httpErrorMessage(response.code, body)))
                            }
                            return@use
                        }
                        val source = response.body?.source() ?: throw IOException("Empty response")
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data.isEmpty() || data == "[DONE]") continue
                            parser.onData(data).forEach { send(it) }
                        }
                        parser.onEnd().forEach { send(it) }
                    }
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    send(StreamEvent.Failure("Network error: ${e.message ?: e.javaClass.simpleName}"))
                } finally {
                    canceller.cancel()
                }
                val wait = retryDelayMs ?: break
                delay(wait)
                attempt++
            }
            send(StreamEvent.Finished)
        }.flowOn(Dispatchers.IO)

    fun isRetryable(code: Int): Boolean = code == 429 || code == 408 || code in 500..599

    fun retryDelay(retryAfter: String?, attempt: Int): Long {
        val seconds = retryAfter?.trim()?.toLongOrNull()
        return (seconds?.times(1_000) ?: (1_000L shl attempt)).coerceIn(500, MAX_RETRY_DELAY_MS)
    }

    /** Pulls the human-readable message out of a provider error body. */
    fun httpErrorMessage(code: Int, body: String): String {
        val detail = errorDetail(body) ?: body.trim().take(400)
        val hint = when (code) {
            401, 403 -> "API key was rejected"
            404 -> "Model not found or not available to this key"
            429 -> "Rate limited or out of quota"
            else -> "HTTP $code"
        }
        return if (detail.isEmpty()) hint else "$hint: $detail"
    }

    private fun errorDetail(body: String): String? = try {
        val trimmed = body.trim()
        val root = if (trimmed.startsWith("[")) JSONArray(trimmed).getJSONObject(0) else JSONObject(trimmed)
        when (val error = root.opt("error")) {
            is JSONObject -> error.stringOrNull("message")
            is String -> error
            else -> root.stringOrNull("message")
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * Android's `optString` returns the text "null" for an explicit JSON null, which leaked the word
 * "null" into chat output. Always read nullable provider strings through this.
 */
internal fun JSONObject.stringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

/** Parses tool arguments. Empty means "no arguments", which is a valid call. */
internal fun parseToolArguments(raw: String): Pair<JSONObject, String?> {
    if (raw.isBlank()) return JSONObject() to null
    return try {
        JSONObject(raw) to null
    } catch (_: Exception) {
        JSONObject() to "Tool arguments were not valid JSON (the response was probably cut off)."
    }
}
