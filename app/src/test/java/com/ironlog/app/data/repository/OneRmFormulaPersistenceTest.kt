package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.training.OneRmFormula
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OneRmFormulaPersistenceTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun `formula survives store reopening and invalid saved values use Epley`() = runBlocking {
        val directory=temporary.newFolder()
        MyObjectBox.builder().directory(directory).build().use { store ->
            val repository=SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            assertEquals(OneRmFormula.EPLEY,withTimeout(5000) { repository.observeOneRmFormula().first() })
            repository.setOneRmFormula(OneRmFormula.LOMBARDI)
        }
        MyObjectBox.builder().directory(directory).build().use { store ->
            val repository=SettingsRepository(store.boxFor(AppSettingEntity::class.java))
            assertEquals(OneRmFormula.LOMBARDI,withTimeout(5000) { repository.observeOneRmFormula().first() })
            repository.setString(ONE_RM_FORMULA_KEY,"corrupt")
            assertEquals(OneRmFormula.EPLEY,withTimeout(5000) { repository.observeOneRmFormula().first() })
        }
    }
}
