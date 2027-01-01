package com.ironlog.app.services

import com.ironlog.app.data.objectbox.AppSettingEntity
import com.ironlog.app.data.objectbox.AppSettingEntity_
import com.ironlog.app.data.objectbox.MyObjectBox
import io.objectbox.BoxStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutRestControlTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = WorkoutClockSnapshot(1_000_000L, 100_000L, 4)
    private val revisionKey = "active_workout_rest_revision"
    private val resume = "ironlog.resume_rest"

    private fun put(store: BoxStore, key: String, value: String) {
        val box = store.boxFor(AppSettingEntity::class.java)
        val row = box.query(AppSettingEntity_.key.equal(key)).build().use { it.findFirst() }
        box.put((row ?: AppSettingEntity()).apply { this.key = key; this.value = value })
    }

    private fun get(store: BoxStore, key: String): String? = store.callInReadTx {
        store.boxFor(AppSettingEntity::class.java).query(AppSettingEntity_.key.equal(key)).build().use { it.findFirst()?.value }
    }

    private fun seed(store: BoxStore, paused: Long = 0L) = store.runInTx {
        put(store, "active_workout_id", "session")
        put(store, revisionKey, "first")
        put(store, WorkoutTimerSettingKeys.REST_END_WALL_MS, if (paused > 0) "0" else "1060000")
        put(store, WorkoutTimerSettingKeys.REST_END_ELAPSED_MS, if (paused > 0) "0" else "160000")
        put(store, WorkoutTimerSettingKeys.REST_BOOT_COUNT, if (paused > 0) "-1" else "4")
        put(store, WorkoutTimerSettingKeys.REST_PAUSED_REMAINING_MS, paused.toString())
    }

    @Test fun pauseResumeAndSkipAreDurableAndRejectCapturedActionsFromEarlierStates() {
        MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
            seed(store)
            val paused = WorkoutNotificationActionInbox.commitRestControl("session", NotificationActionRouter.Actions.PAUSE_REST,
                now, expectedRestEndWallMs = 1_060_000L, expectedRestRevision = "first", store = store)
            assertTrue(paused.applied)
            assertEquals(60_000L, paused.pausedRemainingMs)
            assertEquals("60000", get(store, WorkoutTimerSettingKeys.REST_PAUSED_REMAINING_MS))
            val pauseRevision = get(store, revisionKey)!!
            assertNotEquals("first", pauseRevision)
            assertFalse(WorkoutNotificationActionInbox.commitRestControl("session", resume, now,
                expectedRestEndWallMs = 0L, expectedRestRevision = "first", store = store).applied)
            val resumed = WorkoutNotificationActionInbox.commitRestControl("session", resume,
                now.copy(wallTimeMs = 2_000_000L, elapsedRealtimeMs = 200_000L),
                expectedRestEndWallMs = 0L, expectedRestRevision = pauseRevision, store = store)
            assertTrue(resumed.applied)
            assertEquals(2_060_000L, resumed.wallEndMs)
            assertEquals(260_000L, resumed.elapsedEndMs)
            assertEquals(0L, resumed.pausedRemainingMs)
            assertFalse(WorkoutNotificationActionInbox.commitRestControl("session", resume, now,
                expectedRestEndWallMs = 0L, expectedRestRevision = pauseRevision, store = store).applied)
            val resumeRevision = get(store, revisionKey)!!
            assertTrue(WorkoutNotificationActionInbox.commitRestControl("session", NotificationActionRouter.Actions.PAUSE_REST,
                now.copy(wallTimeMs = 2_000_000L, elapsedRealtimeMs = 200_000L),
                expectedRestEndWallMs = resumed.wallEndMs, expectedRestRevision = resumeRevision, store = store).applied)
            assertFalse(WorkoutNotificationActionInbox.commitRestControl("session", NotificationActionRouter.Actions.SKIP_REST,
                now, expectedRestEndWallMs = 0L, expectedRestRevision = pauseRevision, store = store).applied)
            assertTrue(WorkoutNotificationActionInbox.commitRestControl("session", NotificationActionRouter.Actions.SKIP_REST,
                now, expectedRestEndWallMs = 0L, expectedRestRevision = get(store, revisionKey), store = store).applied)
            assertEquals("0", get(store, WorkoutTimerSettingKeys.REST_PAUSED_REMAINING_MS))
        }
    }

    @Test fun pausedRestSurvivesStoreReopenAndOldSessionOrMissingRevisionCannotResumeIt() {
        val directory = folder.newFolder()
        MyObjectBox.builder().directory(directory).build().use { seed(it, 45_000L) }
        MyObjectBox.builder().directory(directory).build().use { store ->
            assertFalse(WorkoutNotificationActionInbox.commitRestControl("old-session", resume, now,
                expectedRestEndWallMs = 0L, expectedRestRevision = "first", store = store).applied)
            assertFalse(WorkoutNotificationActionInbox.commitRestControl("session", resume, now,
                expectedRestEndWallMs = 0L, expectedRestRevision = "", store = store).applied)
            val resumed = WorkoutNotificationActionInbox.commitRestControl("session", resume, now,
                expectedRestEndWallMs = 0L, expectedRestRevision = "first", store = store)
            assertTrue(resumed.applied)
            assertEquals(1_045_000L, resumed.wallEndMs)
        }
    }

    @Test fun expiredRestsAndSupersededDeadlinesCannotBeResurrectedByShadeControls() {
        MyObjectBox.builder().directory(folder.newFolder()).build().use { store ->
            seed(store)
            assertFalse(WorkoutNotificationActionInbox.commitRestControl("session", NotificationActionRouter.Actions.ADD_30S,
                now, expectedRestEndWallMs = 1_050_000L, expectedRestRevision = "first", store = store).applied)
            val late = now.copy(wallTimeMs = 1_061_000L, elapsedRealtimeMs = 161_000L)
            for (action in listOf(resume, NotificationActionRouter.Actions.PAUSE_REST, NotificationActionRouter.Actions.ADD_30S)) {
                assertFalse(WorkoutNotificationActionInbox.commitRestControl("session", action, late,
                    expectedRestEndWallMs = 1_060_000L, expectedRestRevision = "first", store = store).applied)
            }
        }
    }
}
