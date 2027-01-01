package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.AppSettingEntity
import com.ironlog.app.data.objectbox.AthleteCalibrationEntity
import com.ironlog.app.data.objectbox.MyObjectBox
import com.ironlog.app.data.objectbox.ProgressPhotoEntity
import com.ironlog.app.data.objectbox.WorkoutEntity
import com.ironlog.app.data.objectbox.WorkoutImportProvenanceMigration
import com.ironlog.app.data.objectbox.useRegistered
import com.ironlog.app.domain.intelligence.CloudAiCredential
import com.ironlog.app.data.photos.LocalRestoreSnapshotStore
import com.ironlog.app.services.reconcileAutoBackupSchedule
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackupRestorePoliciesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun cloudAddressAndModeStayLocalInMergeAndReplace() = runBlocking {
        val approved = "https://approved.invalid/v1"
        val other = "https://other.invalid/v1"
        val credential = CloudAiCredential("synthetic-key", approved)
        val otherCredential = CloudAiCredential("other-key", other)
        val local = cloudSettings(approved, "local-model").put("weightUnit", "kg")
        val untrusted = cloudSettings(other, "other-model").put("intelligenceMode", "builtin").put("weightUnit", "lbs")
        for (mode in listOf("merge", "replace")) {
            MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                val repository = ImportExportRepository(store, temporary.newFolder())
                // Older data sometimes stored the object as a double-encoded JSON string.
                settings.setString(IRONLOG_SETTINGS_KEY, JSONObject.quote(local.toString()), "json")
                val exported = repository.exportDatabase().getJSONObject("data").getJSONArray("app_settings")
                    .getJSONObject(0).getString("value")
                assertEquals("kg", JSONObject(exported).getString("weightUnit"))
                assertEquals(0, cloudSettingsForDevice(exported).length())
                val incoming = payload(settingsRow(IRONLOG_SETTINGS_KEY, JSONObject.quote(untrusted.toString()), "json"))
                val impact = repository.previewRestore(incoming, mode)
                repository.runConfirmedImport(incoming, mode, impact.databaseFingerprint)
                val restored = JSONObject(settings.getString(IRONLOG_SETTINGS_KEY)!!)
                assertEquals("lbs", restored.getString("weightUnit"))
                assertEquals("cloud_ai", restored.getString("intelligenceMode"))
                assertEquals("custom", restored.getString("cloudAiProviderPreset"))
                assertEquals("local-model", restored.getString("cloudAiModelName"))
                assertEquals("Local AI", restored.getString("cloudAiDisplayName"))
                assertEquals("openai", restored.getString("cloudAiApiFormat"))
                val restoredUrl = restored.getString("cloudAiBaseUrl")
                assertEquals("synthetic-key", credential.keyFor(restoredUrl))
                assertEquals("", otherCredential.keyFor(restoredUrl))
                assertEquals("", credential.keyFor(other))
                assertEquals("", CloudAiCredential("legacy-key", null).keyFor(restoredUrl))

                val withoutSettings = """{"type":"ironlog_watermelon_export","version":1,"data":{"workouts":[{"id":"workout","name":"Workout","status":"completed","started_at":1}]}}"""
                val emptyImpact = repository.previewRestore(withoutSettings, "replace")
                repository.runConfirmedImport(withoutSettings, "replace", emptyImpact.databaseFingerprint)
                assertEquals(approved, JSONObject(settings.getString(IRONLOG_SETTINGS_KEY)!!).getString("cloudAiBaseUrl"))
            }
        }
    }

    @Test fun restoringBackupSwitchAppliesScheduleInBothDirections() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            val repository = ImportExportRepository(store, temporary.newFolder())
            var appliedSchedule: Pair<Int, Int>? = 3 to 0
            suspend fun restoreAndApply(enabled: Boolean) {
                val incoming = payload(
                    settingsRow("auto_backup_enabled", enabled.toString(), "boolean"),
                    settingsRow("auto_backup_hour", "05"),
                    settingsRow("auto_backup_minute", "20"),
                )
                val impact = repository.previewRestore(incoming, "replace")
                repository.runConfirmedImport(incoming, "replace", impact.databaseFingerprint)
                reconcileAutoBackupSchedule(settings, { hour, minute -> appliedSchedule = hour to minute }, { appliedSchedule = null })
            }
            restoreAndApply(false)
            assertNull(appliedSchedule)
            restoreAndApply(true)
            assertEquals(5 to 20, appliedSchedule)
        }
    }

    @Test fun photoOnlyCheckpointStillRestoresAfterRemovingRecoveryPhotos() = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val files = temporary.newFolder()
            val photoDirectory = File(files, "progress_photos").apply { mkdir() }
            val image = File(photoDirectory, "photo_123.jpg").apply { writeText("synthetic image") }
            val recovery = File(files, "restore-recovery")
            val snapshots = LocalRestoreSnapshotStore(files, recovery, "test.fileprovider")
            val repository = ImportExportRepository(store, recovery, snapshots)
            val photos = store.boxFor(ProgressPhotoEntity::class.java)
            photos.put(ProgressPhotoEntity().apply { uid = "photo"; fileUri = image.toURI().toString() })
            val incoming = """{"type":"ironlog_watermelon_export","version":1,"data":{"workouts":[{"id":"workout","name":"Workout","status":"completed","started_at":1}]}}"""
            val impact = repository.previewRestore(incoming, "replace")
            val replaced = repository.runConfirmedImport(incoming, "replace", impact.databaseFingerprint)
            val checkpoint = File(requireNotNull(replaced.recoverySnapshot))
            assertTrue(repository.hasRecoveryPhotoCopies())

            repository.removeRecoveryPhotoCopies()
            assertFalse(repository.hasRecoveryPhotoCopies())
            val redacted = checkpoint.readText()
            val restore = repository.previewRestore(redacted, "replace")
            assertTrue(restore.preview.valid)
            assertTrue(restore.preview.replacementSafe)
            repository.runConfirmedImport(redacted, "replace", restore.databaseFingerprint, checkpoint)
            assertEquals(0L, photos.count())
            assertEquals(0L, store.boxFor(WorkoutEntity::class.java).count())
        }
    }

    @Test fun mileageMergeAndMigrationKeepFastestPositiveTime() = runBlocking {
        val cases = listOf(480 to 600, 600 to 480, 480 to 0, 0 to 480, 0 to 0, -1 to 0)
        MyObjectBox.builder().directory(temporary.newFolder()).build().useRegistered { store ->
            val calibrations = store.boxFor(AthleteCalibrationEntity::class.java)
            val repository = ImportExportRepository(store, temporary.newFolder())
            for ((first, second) in cases) {
                val expected = if (first == 480 || second == 480) 480 else 0
                calibrations.removeAll()
                calibrations.put(calibration("local", first))
                val incoming = JSONObject(payload())
                incoming.getJSONObject("data").put("athlete_calibrations", JSONArray().put(
                    JSONObject().put("offline_user_id", "local").put("baseline_mile_run_seconds", second),
                ))
                repository.runConfirmedImport(incoming.toString(), "merge")
                assertEquals(expected, calibrations.all.single().baselineMileRunSeconds)

                calibrations.removeAll()
                calibrations.put(listOf(calibration("one", first), calibration("two", second)))
                WorkoutImportProvenanceMigration.run(store)
                assertEquals(expected, calibrations.all.single().baselineMileRunSeconds)
            }
        }
    }

    private fun cloudSettings(baseUrl: String, model: String): JSONObject = JSONObject()
        .put("intelligenceMode", "cloud_ai")
        .put("cloudAiProviderPreset", "custom")
        .put("cloudAiBaseUrl", baseUrl)
        .put("cloudAiModelName", model)
        .put("cloudAiDisplayName", if (model == "local-model") "Local AI" else "Other AI")
        .put("cloudAiApiFormat", if (model == "local-model") "openai" else "anthropic")

    private fun settingsRow(key: String, value: String, type: String = "string"): JSONObject =
        JSONObject().put("id", key).put("key", key).put("value", value).put("value_type", type)

    private fun payload(vararg settings: JSONObject): String = JSONObject()
        .put("type", ImportExportRepository.EXPORT_TYPE)
        .put("version", ImportExportRepository.EXPORT_VERSION)
        .put("data", JSONObject().put("app_settings", JSONArray(settings.toList()))).toString()

    private fun calibration(owner: String, seconds: Int) = AthleteCalibrationEntity().apply {
        offlineUserId = owner
        baselineMileRunSeconds = seconds
    }
}
