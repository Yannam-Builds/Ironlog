package com.ironlog.app.ui.screens.intelligence

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ironlog.app.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import java.security.MessageDigest

/** Bounded process cache, keyed by the complete request context, never by tab alone. */
internal class InsightTextCache {
    private val entries = linkedMapOf<Pair<String, String>, String>()
    operator fun get(context: String, tab: String): String? = entries[context to tab]
    fun put(context: String, tab: String, text: String) {
        if (text.isBlank()) return
        val key = context to tab
        entries.remove(key)
        entries[key] = text
        while (entries.size > 32) entries.remove(entries.keys.first())
    }
    fun remove(context: String, tab: String) { entries.remove(context to tab) }
}

/** Digest avoids storing credentials/personal history in cache keys or diagnostic text. */
internal fun insightContextKey(vararg values: Any?): String {
    val digest = MessageDigest.getInstance("SHA-256")
    values.forEach { value ->
        val bytes = value.toString().toByteArray(Charsets.UTF_8)
        digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

@Composable
internal fun insightWeightUnit(): String {
    val repo = remember { SettingsRepository() }
    val flow = remember(repo) { repo.observeStrings(setOf("ironlog_settings")).flowOn(Dispatchers.IO) }
    val settings by flow.collectAsStateWithLifecycle(initialValue = emptyMap())
    return remember(settings["ironlog_settings"]) {
        runCatching { org.json.JSONObject(settings["ironlog_settings"].orEmpty()).optString("weightUnit", "kg") }.getOrDefault("kg")
    }
}
