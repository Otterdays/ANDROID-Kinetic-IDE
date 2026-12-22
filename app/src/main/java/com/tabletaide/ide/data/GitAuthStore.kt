package com.tabletaide.ide.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS = "kinetic_git_auth"
private const val KEY_ALIAS = "kinetic_git_auth_key"

@Singleton
class GitAuthStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val cipher = KeystoreCipher(KEY_ALIAS)
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(host: String): GitAuthEntry? {
        val normalizedHost = host.trim().lowercase()
        if (normalizedHost.isEmpty()) return null
        val username = prefs.getString(usernameKey(normalizedHost), null)?.trim().orEmpty()
        val encrypted = prefs.getString(tokenKey(normalizedHost), null)?.trim().orEmpty()
        if (encrypted.isEmpty()) return null
        val token = cipher.decrypt(encrypted) ?: return null
        return GitAuthEntry(
            host = normalizedHost,
            username = username.ifEmpty { defaultGitUsernameForHost(normalizedHost) },
            token = token,
        )
    }

    fun peek(host: String): GitSavedAuthState? {
        val normalizedHost = host.trim().lowercase()
        if (normalizedHost.isEmpty()) return null
        val encrypted = prefs.getString(tokenKey(normalizedHost), null)?.trim().orEmpty()
        if (encrypted.isEmpty()) return null
        val username = prefs.getString(usernameKey(normalizedHost), null)?.trim().orEmpty()
        return GitSavedAuthState(
            host = normalizedHost,
            suggestedUsername = username.ifEmpty { defaultGitUsernameForHost(normalizedHost) },
            hasSavedToken = true,
        )
    }

    fun save(entry: GitAuthEntry) {
        val normalizedHost = entry.host.trim().lowercase()
        if (normalizedHost.isEmpty()) return
        val encrypted = cipher.encrypt(entry.token.trim())
        prefs.edit()
            .putString(usernameKey(normalizedHost), entry.username.trim())
            .putString(tokenKey(normalizedHost), encrypted)
            .apply()
    }

    fun clear(host: String) {
        val normalizedHost = host.trim().lowercase()
        prefs.edit()
            .remove(usernameKey(normalizedHost))
            .remove(tokenKey(normalizedHost))
            .apply()
    }

    private fun usernameKey(host: String): String = "username_$host"

    private fun tokenKey(host: String): String = "token_$host"
}
