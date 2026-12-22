package com.tabletaide.ide.data

import com.tabletaide.ide.agent.SseTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LlmModelFetchService @Inject constructor(
    private val httpClient: OkHttpClient,
    private val providerStore: LlmProviderStore,
) {
    suspend fun fetchForProvider(provider: LlmProvider): Result<List<LlmModelOption>> =
        withContext(Dispatchers.IO) {
            val apiKey = providerStore.resolveApiKey(provider)
            if (apiKey.isBlank()) {
                return@withContext Result.success(emptyList())
            }
            when (provider) {
                LlmProvider.OPENROUTER -> fetchOpenRouterModels(apiKey)
                LlmProvider.GEMINI -> fetchGeminiModels(apiKey)
                LlmProvider.ANTHROPIC -> fetchSimple(
                    Request.Builder()
                        .url("https://api.anthropic.com/v1/models?limit=100")
                        .addHeader("x-api-key", apiKey)
                        .addHeader("anthropic-version", "2023-06-01"),
                    ProviderModelParsers::parseAnthropic,
                )
                LlmProvider.OPENAI -> fetchSimple(
                    Request.Builder()
                        .url("https://api.openai.com/v1/models")
                        .addHeader("Authorization", "Bearer $apiKey"),
                    ProviderModelParsers::parseOpenAi,
                )
                LlmProvider.GROK -> fetchSimple(
                    Request.Builder()
                        .url("https://api.x.ai/v1/models")
                        .addHeader("Authorization", "Bearer $apiKey"),
                    ProviderModelParsers::parseGrok,
                )
            }
        }

    private fun fetchOpenRouterModels(apiKey: String): Result<List<LlmModelOption>> = fetchSimple(
        Request.Builder()
            .url("https://openrouter.ai/api/v1/models")
            .addHeader("Authorization", "Bearer $apiKey"),
    ) { OpenRouterModelParser.parse(it) }

    private fun fetchSimple(
        request: Request.Builder,
        parse: (String) -> List<LlmModelOption>,
    ): Result<List<LlmModelOption>> = try {
        httpClient.newCall(request.get().build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.isSuccessful) {
                Result.success(parse(body))
            } else {
                Result.failure(IllegalStateException(SseTransport.httpErrorMessage(response.code, body)))
            }
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun fetchGeminiModels(apiKey: String): Result<List<LlmModelOption>> {
        val collected = mutableListOf<LlmModelOption>()
        var pageToken: String? = null
        var pages = 0
        return try {
            while (pages < MAX_GEMINI_PAGES) {
                val urlBuilder = StringBuilder(
                    "https://generativelanguage.googleapis.com/v1beta/models" +
                        "?pageSize=$GEMINI_PAGE_SIZE",
                )
                if (!pageToken.isNullOrBlank()) {
                    urlBuilder.append("&pageToken=").append(pageToken)
                }
                val request = Request.Builder()
                    .url(urlBuilder.toString())
                    .addHeader("x-goog-api-key", apiKey)
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return Result.failure(
                            IllegalStateException(SseTransport.httpErrorMessage(response.code, body)),
                        )
                    }
                    val page = GeminiModelParser.parsePage(body)
                    collected += page.models
                    pageToken = page.nextPageToken
                }
                pages++
                if (pageToken.isNullOrBlank()) break
            }
            Result.success(GeminiModelParser.sortForPicker(collected.distinctBy { it.id }))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private const val GEMINI_PAGE_SIZE = 100
        private const val MAX_GEMINI_PAGES = 10
    }
}
