package com.ironlog.app.ui.screens.cardio.replay

import java.net.URI

/** Shared with Web terrain-config.ts and the bundled CSP. No wildcard origins. */
object ReplayWebSecurity {
    fun bridgeInteger(value: Any?, minimum: Long = 0): Long? {
        if (value !is Number) return null
        val number = value.toDouble()
        if (!number.isFinite() || number < minimum.toDouble() || number > 9007199254740991.0 || number % 1.0 != 0.0) return null
        return number.toLong()
    }
    const val ORIGIN = "https://appassets.androidplatform.net"
    const val PLAYER_URL = "$ORIGIN/assets/replay/replay.html"
    val PROVIDER_HOSTS = setOf("tiles.openfreemap.org", "tiles.mapterhorn.com")
    private val CREDIT_HOSTS = setOf("mapterhorn.com","openfreemap.org","openmaptiles.org","www.openmaptiles.org","openstreetmap.org","www.openstreetmap.org","maplibre.org")
    fun externalCreditAllowed(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.rawUserInfo == null && uri.host in CREDIT_HOSTS && uri.port in setOf(-1,443)
    }.getOrDefault(false)
    fun providerAllowed(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.rawUserInfo == null && uri.host in PROVIDER_HOSTS && uri.port in setOf(-1,443)
    }.getOrDefault(false)
    fun localAssetAllowed(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.host == "appassets.androidplatform.net" && uri.rawUserInfo == null && uri.port in setOf(-1,443) &&
            uri.rawPath.startsWith("/assets/replay/") && !uri.rawPath.contains("%",true) && uri.path.split('/').none { it == ".." || it == "." }
    }.getOrDefault(false)
}

/** Exact source/generation and single in-order outstanding packet; duplicate/stale ACKs do nothing. */
class ReplayAcknowledgements(private val sourceId: String, private val generation: Long) {
    private var pending: Int? = null
    private var closed = false
    fun expect(index: Int) { check(!closed && pending == null); pending = index }
    fun acknowledge(source: String, epoch: Long, index: Int): Boolean {
        if (closed || source != sourceId || epoch != generation || pending != index) return false
        pending = null; return true
    }
    fun close() { closed = true; pending = null }
}
