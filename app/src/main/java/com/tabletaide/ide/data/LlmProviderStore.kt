package com.tabletaide.ide.data

import android.content.Context
import com.tabletaide.ide.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class LlmProvider(
    val id: String,
    val brandLabel: String,
    val displayName: String = brandLabel,
) {
    ANTHROPIC("anthropic", "Claude"),
    GEMINI("gemini", "Gemini"),
    OPENAI("openai", "OpenAI"),
    GROK("grok", "Grok"),
    OPENROUTER("openrouter", "OpenRouter"),
}

data class LlmCredentialState(
    val anthropicApiKey: String = "",
    val geminiApiKey: String = "",
    val openAiApiKey: String = "",
    val grokApiKey: String = "",
    val openRouterApiKey: String = "",
    /** Providers with a key compiled in from local.properties. */
    val builtInProviders: Set<LlmProvider> = emptySet(),
) {
    fun storedKey(provider: LlmProvider): String = when (provider) {
        LlmProvider.ANTHROPIC -> anthropicApiKey
        LlmProvider.GEMINI -> geminiApiKey
        LlmProvider.OPENAI -> openAiApiKey
        LlmProvider.GROK -> grokApiKey
        LlmProvider.OPENROUTER -> openRouterApiKey
    }

    fun hasKey(provider: LlmProvider): Boolean =
        storedKey(provider).isNotBlank() || provider in builtInProviders

    fun hasAnyKey(): Boolean = LlmProvider.entries.any(::hasKey)
}

data class LlmSelectionState(
    val provider: LlmProvider,
    val modelId: String,
    val modelDisplayName: String? = null,
) {
    val label: String
        get() = when {
            !modelDisplayName.isNullOrBlank() -> modelDisplayName
            modelId.isNotBlank() -> modelId
            else -> "No model selected"
        }

    val hasModel: Boolean get() = modelId.isNotBlank()
}

@Singleton
class LlmProviderStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs get() = context.getSharedPreferences("kinetic_llm_settings", Context.MODE_PRIVATE)
    private val providerKey = "llm_provider"
    private val cipher = KeystoreCipher("kinetic_llm_keys")
    private val keyCache = ConcurrentHashMap<LlmProvider, String>()

    fun getProvider(): LlmProvider {
        val id = prefs.getString(providerKey, null) ?: return LlmProvider.ANTHROPIC
        return LlmProvider.entries.find { it.id == id } ?: LlmProvider.ANTHROPIC
    }

    fun setProvider(provider: LlmProvider) {
        prefs.edit().putString(providerKey, provider.id).apply()
    }

    fun getSelectedModel(provider: LlmProvider = getProvider()): String =
        prefs.getString(modelKey(provider), null).orEmpty().trim()

    fun setSelectedModel(provider: LlmProvider, modelId: String) {
        prefs.edit().putString(modelKey(provider), modelId.trim()).apply()
    }

    fun getSelection(): LlmSelectionState {
        val provider = getProvider()
        return LlmSelectionState(provider = provider, modelId = getSelectedModel(provider))
    }

    fun setSelection(provider: LlmProvider, modelId: String) {
        setProvider(provider)
        setSelectedModel(provider, modelId)
    }

    fun getCredentialState(): LlmCredentialState {
        return LlmCredentialState(
            anthropicApiKey = readKey(LlmProvider.ANTHROPIC),
            geminiApiKey = readKey(LlmProvider.GEMINI),
            openAiApiKey = readKey(LlmProvider.OPENAI),
            grokApiKey = readKey(LlmProvider.GROK),
            openRouterApiKey = readKey(LlmProvider.OPENROUTER),
            builtInProviders = LlmProvider.entries.filterTo(mutableSetOf()) { builtInKey(it).isNotBlank() },
        )
    }

    fun resolveApiKey(provider: LlmProvider): String {
        return readKey(provider).ifBlank { builtInKey(provider) }
    }

    private fun builtInKey(provider: LlmProvider): String =
        when (provider) {
            LlmProvider.ANTHROPIC -> BuildConfig.ANTHROPIC_API_KEY
            LlmProvider.GEMINI -> BuildConfig.GEMINI_API_KEY
            LlmProvider.OPENAI -> BuildConfig.OPENAI_API_KEY
            LlmProvider.GROK -> BuildConfig.GROK_API_KEY
            LlmProvider.OPENROUTER -> BuildConfig.OPENROUTER_API_KEY
        }

    fun setApiKey(provider: LlmProvider, apiKey: String) {
        val trimmed = apiKey.trim()
        val stored = if (trimmed.isEmpty()) "" else ENCRYPTED_PREFIX + cipher.encrypt(trimmed)
        prefs.edit().putString(keyName(provider), stored).apply()
        keyCache[provider] = trimmed
    }

    private fun readKey(provider: LlmProvider): String = keyCache.getOrPut(provider) {
        val raw = prefs.getString(keyName(provider), "").orEmpty()
        when {
            raw.isEmpty() -> ""
            raw.startsWith(ENCRYPTED_PREFIX) -> cipher.decrypt(raw.removePrefix(ENCRYPTED_PREFIX)).orEmpty()
            else -> {
                // Older versions stored keys in plain text; upgrade them on first read.
                runCatching { cipher.encrypt(raw) }.onSuccess {
                    prefs.edit().putString(keyName(provider), ENCRYPTED_PREFIX + it).apply()
                }
                raw
            }
        }
    }

    private fun keyName(provider: LlmProvider): String = "${provider.id}_api_key"

    private fun modelKey(provider: LlmProvider): String = "llm_model_${provider.id}"

    private companion object {
        const val ENCRYPTED_PREFIX = "enc1:"
    }
}
