package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutRestCleanupTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `completion and discard clear only their session rules and retain portable defaults`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
                val repo = WorkoutRepository(settings, store)
                for (completed in listOf(true, false)) {
                    val uid = if (completed) "completed" else "discarded"
                    store.boxFor(WorkoutEntity::class.java).put(WorkoutEntity().apply {
                        this.uid = uid; status = "active"; startedAt = System.currentTimeMillis()
                    })
                    settings.setString("active_workout_id", uid)
                    settings.setString("rest_policy_v1:session:$uid", "{\"version\":1,\"rows\":{}}", "json")
                    settings.setString("rest_policy_v1:session:other", "untouched")
                    settings.setString("rest_policy_v1:exercise:bench", "remembered")
                    settings.setString("rest_policy_v1:plan:row", "remembered plan")
                    if (completed) repo.completeWorkout(uid) else repo.abandonWorkout(uid)
                    assertNull(settings.getString("rest_policy_v1:session:$uid"))
                    assertEquals("untouched", settings.getString("rest_policy_v1:session:other"))
                    assertEquals("remembered", settings.getString("rest_policy_v1:exercise:bench"))
                    assertEquals("remembered plan", settings.getString("rest_policy_v1:plan:row"))
                }
            } finally { store.closeThreadResources() }
        }
    }
}
