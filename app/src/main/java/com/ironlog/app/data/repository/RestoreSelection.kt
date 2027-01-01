package com.ironlog.app.data.repository

import org.json.JSONArray
import org.json.JSONObject

internal enum class RestoreSelection(val label: String) {
    ALL("Entire backup"),
    TRAINING("Workouts and other data"),
    CARDIO("GPS and cardio activities"),
}

/** Selection is applied only to the canonical backup format. Partial restores always merge. */
internal fun selectRestorePayload(text: String, selection: RestoreSelection): String {
    if (selection == RestoreSelection.ALL) return text
    val payload = JSONObject(text)
    require(payload.optString("type") == ImportExportRepository.EXPORT_TYPE &&
        payload.optInt("version") == ImportExportRepository.EXPORT_VERSION) {
        "Restore the entire backup to import this older file."
    }
    when (selection) {
        RestoreSelection.TRAINING -> payload.remove("cardio")
        RestoreSelection.CARDIO -> {
            require(payload.optJSONObject("cardio") != null) { "This backup has no cardio section." }
            payload.put("data", emptyBackupTrainingData())
            payload.remove("appearance")
            payload.remove("_ironlog_local_photo_manifest")
        }
        RestoreSelection.ALL -> Unit
    }
    return payload.toString()
}

internal fun emptyBackupTrainingData(): JSONObject = JSONObject().apply {
    FULL_BACKUP_DATA_SECTIONS.forEach { section -> put(section, JSONArray()) }
}
