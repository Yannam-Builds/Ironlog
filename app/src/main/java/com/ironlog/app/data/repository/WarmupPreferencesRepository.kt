package com.ironlog.app.data.repository

import com.ironlog.app.domain.training.WarmupPreset
import kotlinx.serialization.json.Json

object WarmupPreferencesCodec {
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    fun encode(preset: WarmupPreset): String = "{\"version\":1,\"preset\":"+json.encodeToString(WarmupPreset.serializer(),preset.validated())+"}"
    fun decode(raw: String?): WarmupPreset {
        if(raw.isNullOrBlank()) return WarmupPreset()
        val root=org.json.JSONObject(raw)
        require(root.getInt("version")==1) { "Unsupported warmup preset version" }
        return json.decodeFromString(WarmupPreset.serializer(),root.getJSONObject("preset").toString()).validated()
    }
}
/** Uses the portable settings table; old backups migrate to the existing four-step prescription. */
class WarmupPreferencesRepository(private val settings: SettingsRepository=SettingsRepository()) {
    companion object { const val KEY="warmup_preset_v1" }
    suspend fun read(): WarmupPreset=WarmupPreferencesCodec.decode(settings.getString(KEY))
    suspend fun save(preset: WarmupPreset) { settings.setString(KEY,WarmupPreferencesCodec.encode(preset),"json") }
}
