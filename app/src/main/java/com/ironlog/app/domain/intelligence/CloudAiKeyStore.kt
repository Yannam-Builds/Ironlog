package com.ironlog.app.domain.intelligence

import com.ironlog.app.util.commitChecked
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Per-provider encrypted API key storage.
 * Each provider (openai, claude, gemini, …) gets its own slot.
 * Keys are NEVER stored in IronLogSettings or ObjectBox.
 * Never log or print values returned by [load].
 */
object CloudAiKeyStore {
    private val changes = MutableStateFlow(0L)
    /** Invalidation signal only; API keys never enter observable app/settings state. */
    val revision = changes.asStateFlow()

    private const val PREFS_FILE = "cloud_ai_key_store"
    // Legacy single-key name kept for migration reads.
    private const val KEY_LEGACY = "api_key"

    private fun prefs(context: Context) = EncryptedSharedPreferences.create(
        context,
        PREFS_FILE,
        MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private fun keyFor(provider: String) = "api_key_${provider.ifBlank { "custom" }}"
    private fun endpointFor(provider: String) = "endpoint_${provider.ifBlank { "custom" }}"

    /** Saves the key only after the user confirms the provider address in Settings or onboarding. */
    fun save(context: Context, provider: String, baseUrl: String, key: String) {
        val normalized = key.trim()
        require(normalized.isNotEmpty()) { "API key cannot be blank" }
        require(runCatching { CloudAiEngine.validatedProviderUrl(baseUrl, "models") }.isSuccess) { "Invalid Cloud AI server URL" }
        storeCredential(context, provider, CloudAiCredential(normalized, normalizeCloudEndpoint(baseUrl)))
    }

    @Synchronized
    internal fun storeCredential(context: Context, provider: String, credential: CloudAiCredential?) {
        val committed = runCatching {
            writeCredential(prefs(context), provider, credential)
        }.getOrElse { throw IllegalStateException("Could not store the API key securely", it) }
        check(committed) { "Could not store the API key securely" }
        changes.update { it + 1 }
    }

    /** Legacy keys have no confirmed endpoint and cannot authorize a request. */
    fun load(context: Context, provider: String, baseUrl: String): String =
        savedCredential(context, provider)?.keyFor(baseUrl).orEmpty()

    @Synchronized
    internal fun savedCredential(context: Context, provider: String): CloudAiCredential? = runCatching {
        val p = prefs(context)
        val key = p.getString(keyFor(provider), "").orEmpty().trim()
        key.takeIf(String::isNotEmpty)?.let { CloudAiCredential(it, p.getString(endpointFor(provider), null)) }
    }.getOrNull()

    @Synchronized
    fun migrateLegacy(context: Context, recordedProvider: String?) {
        val p = prefs(context)
        val migration = legacyKeyMigration(
            p.getString(KEY_LEGACY, "").orEmpty(),
            recordedProvider?.let { p.getString(keyFor(it), "") }.orEmpty(),
            recordedProvider,
        ) ?: return
        check(writeCredential(p, migration.provider, CloudAiCredential(migration.key, null))) {
            "Could not migrate the API key securely"
        }
        changes.update { it + 1 }
    }

    /** Deletes the stored API key for [provider]. */
    fun clear(context: Context, provider: String) = storeCredential(context, provider, null)

    // KTX edit(commit = true) drops the disk-write result. Never signal a successful key change on failure.
    private fun writeCredential(store: SharedPreferences, provider: String, credential: CloudAiCredential?): Boolean {
        return store.commitChecked {
            if (credential == null) remove(keyFor(provider)) else putString(keyFor(provider), credential.key)
            val endpoint = credential?.endpoint
            if (endpoint == null) remove(endpointFor(provider)) else putString(endpointFor(provider), endpoint)
            remove(KEY_LEGACY)
        }
    }
}

internal class CloudAiCredential(val key: String, val endpoint: String?) {
    fun keyFor(baseUrl: String): String =
        key.takeIf { !endpoint.isNullOrBlank() && endpoint == normalizeCloudEndpoint(baseUrl) }.orEmpty()
}

internal fun normalizeCloudEndpoint(baseUrl: String): String = baseUrl.trim().trimEnd('/')
