package com.ironlog.app.data.seed

import com.ironlog.app.data.objectbox.AppSettingEntity
import com.ironlog.app.data.objectbox.ExerciseEntity
import com.ironlog.app.data.objectbox.MyObjectBox
import com.ironlog.app.data.objectbox.ObjectBoxThreads
import com.ironlog.app.data.repository.ExerciseRepository
import com.ironlog.app.data.repository.SettingsRepository
import com.ironlog.app.domain.search.ExerciseSearchText
import com.ironlog.app.util.exerciseAliasExactlyMatchingQuery
import com.ironlog.app.util.exerciseAliasMatchingQuery
import com.ironlog.app.util.normalizeExerciseNameKey
import com.ironlog.app.util.queryExerciseSearch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExerciseCatalogNameUpdateTest {
    @get:Rule val temporary = TemporaryFolder()
    private val assets = File("src/main/assets")

    @Test fun `fresh catalog exposes all upstream spellings and accurate kettlebell muscle roles`() = runBlocking {
        withCatalog { seed, repo ->
            assertTrue(seed.seedExercisesIfNeeded().seeded)
            assertTrue(seed.applyCatalogNameUpdate())
            val entries = repo.getExercisesSnapshot()
            val byId = entries.associateBy { it.id }
            val aliases = JSONObject(File(assets, "ironlog/exercise_catalog_names_v1.json").readText()).getJSONArray("aliases")
            assertEquals(154, aliases.length())
            for (index in 0 until aliases.length()) {
                val mapping = aliases.getJSONObject(index)
                val target = byId.getValue(mapping.getString("id"))
                val spelling = mapping.getString("alias")
                assertEquals(mapping.getString("name"), target.name)
                assertTrue(spelling, spelling in target.aliases)
                // Every upstream spelling is still an exact alternate name and still finds its exercise.
                assertEquals(spelling, exerciseAliasExactlyMatchingQuery(target, spelling))
                assertTrue(spelling, queryExerciseSearch(entries, spelling).any { it.id == target.id })
                // "Also known as" appears only when the spelling differs from the name beyond case and punctuation.
                val sameAsName = ExerciseSearchText.norm(spelling).replace(" ", "") ==
                    ExerciseSearchText.norm(target.name).replace(" ", "")
                assertEquals(spelling, if (sameAsName) null else spelling, exerciseAliasMatchingQuery(target, spelling))
            }
            val bike = queryExerciseSearch(entries, "Air Bike").first { it.name == "Bicycle Crunch" }
            assertEquals("Air Bike", exerciseAliasMatchingQuery(bike, "Air Bike"))
            val halo = entries.single { it.name == "Kettlebell Halo with Overhead Extension" }
            assertEquals(setOf("Shoulders", "Triceps"), halo.primaryMuscles.toSet())
            assertEquals(setOf("Traps", "Middle Back", "Abdominals"), halo.secondaryMuscles.toSet())
            val extension = entries.single { it.name == "Kettlebell Overhead Triceps Extension" }
            assertEquals(listOf("Triceps"), extension.primaryMuscles)
            assertEquals(setOf("Shoulders", "Abdominals"), extension.secondaryMuscles.toSet())
            assertEquals("weight_reps", halo.trackingType)
            assertEquals("weight_reps", extension.trackingType)
            assertFalse(seed.applyCatalogNameUpdate())
            assertEquals(entries.size, repo.getExercisesSnapshot().size)
        }
    }

    @Test fun `upgrade retains existing workout identity aliases and user created names`() = runBlocking {
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        ObjectBoxThreads.register(store)
        try {
            val box = store.boxFor(ExerciseEntity::class.java)
            val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            settings.markExerciseSeedComplete()
            val older = ExerciseEntity().apply {
                uid = "older-pullup-id"
                name = "Pull-up"
                normalizedName = normalizeExerciseNameKey(name)
                source = "built_in"
                aliasesJson = "[\"My prior alias\"]"
            }
            val custom = ExerciseEntity().apply {
                uid = "custom-kettlebell-extension"
                name = "Kettlebell Overhead Triceps Extension"
                normalizedName = normalizeExerciseNameKey(name)
                isCustom = true
                source = "user_custom"
            }
            box.put(listOf(older, custom))
            val seed = ExerciseSeed({ File(assets, it).readText() }, settings, store)
            assertTrue(seed.applyCatalogNameUpdate())
            assertFalse(seed.applyCatalogNameUpdate())
            val results = ExerciseRepository(boxStore = store).getExercisesSnapshot()
            val pullUp = results.single { it.name == older.name }
            assertEquals(older.uid, pullUp.id)
            assertTrue(pullUp.aliases.containsAll(listOf("My prior alias", "Pullups")))
            val extension = results.single { it.name == custom.name }
            assertEquals(custom.uid, extension.id)
            assertTrue(extension.isCustom)
        } finally {
            ObjectBoxThreads.unregister(store)
            store.closeThreadResources()
            store.close()
        }
    }

    private suspend fun withCatalog(block: suspend (ExerciseSeed, ExerciseRepository) -> Unit) {
        val store = MyObjectBox.builder().directory(temporary.newFolder()).build()
        ObjectBoxThreads.register(store)
        try {
            val settings = SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            block(ExerciseSeed({ File(assets, it).readText() }, settings, store), ExerciseRepository(boxStore = store))
        } finally {
            ObjectBoxThreads.unregister(store)
            store.closeThreadResources()
            store.close()
        }
    }
}
