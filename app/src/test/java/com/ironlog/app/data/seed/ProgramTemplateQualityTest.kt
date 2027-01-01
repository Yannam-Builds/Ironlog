package com.ironlog.app.data.seed

import org.junit.Assert.*
import org.junit.Test

class ProgramTemplateQualityTest {
    private fun template(id: String) = PROGRAM_TEMPLATES.single { it.id == id }

    @Test fun `minimalist names identify exactly A B and optional C`() {
        assertEquals(listOf("MINIMAL A", "MINIMAL B", "MINIMAL C"), template("minimalist_full_body_23").days.map { it.name })
    }

    @Test fun `each selectable day has an unambiguous name within its template`() {
        PROGRAM_TEMPLATES.forEach { template ->
            assertEquals(template.id, template.days.size, template.days.map { it.name }.distinct().size)
        }
    }

    @Test fun `exact exercise duplicates are removed and differing doses are explained`() {
        PROGRAM_TEMPLATES.forEach { template -> template.days.forEach { day ->
            assertEquals("${template.id}/${day.name}", day.exercises.size, day.exercises.distinct().size)
            day.exercises.groupBy { it.name }.values.filter { it.size > 1 }.forEach { rows ->
                assertTrue("${template.id}/${day.name}/${rows.first().name}", rows.all { !it.notes.isNullOrBlank() })
            }
        } }
        val pull = template("home_dumbbell_bench_program").days.single { it.name == "HOME PULL" }
        assertEquals(listOf(4 to "10", 3 to "12"), pull.exercises.filter { it.name == "One-Arm Dumbbell Row" }.map { it.sets to it.reps })
        template("resistance_band_only_program").days.filter { it.name.orEmpty().contains("LOWER") }.forEach { day ->
            assertEquals(1, day.exercises.count { it.name == "Band Squat" })
        }
    }

    @Test fun `calisthenics split days keep their named push or pull focus`() {
        PROGRAM_TEMPLATES.flatMap { it.days }.forEach { day ->
            if (day.name == "CALI PUSH") assertFalse(day.exercises.any { it.name == "Pull-Up" })
            if (day.name == "CALI PULL") assertFalse(day.exercises.any { it.name == "Push-Up" })
        }
    }

    @Test fun `shoulder and chest focus days use the requested focused accessories`() {
        PROGRAM_TEMPLATES.flatMap { it.days }.forEach { day ->
            if (day.name.orEmpty().startsWith("SHOULDERS")) assertFalse(day.exercises.any { it.name == "Cable Fly" })
            if (day.name == "SHOULDERS" || day.name.orEmpty().startsWith("SHOULDERS A") || day.name.orEmpty().startsWith("SHOULDERS B"))
                assertFalse(day.exercises.any { it.name == "Tricep Pushdown" })
            if (day.name == "CHEST" || day.name.orEmpty().startsWith("CHEST A") || day.name.orEmpty().startsWith("CHEST B"))
                assertFalse(day.exercises.any { it.name in setOf("Skull Crusher", "Lateral Raise") })
        }
        listOf("arm_specialization_block", "chest_specialization_block", "back_width_thickness_block", "shoulder_specialization_block").forEach { id ->
            val days = template(id).days
            assertNotEquals(id, days[0].exercises.map { it.name }, days[3].exercises.map { it.name })
        }
    }

    @Test fun `aesthetic upper prescribes one resolvable movement with an accessible alternative in notes`() {
        val upper = template("aesthetic-split-default").days.single { it.name == "UPPER" }
        assertEquals("Weighted Pull-Up", upper.exercises.first().name)
        assertTrue(upper.exercises.first().notes.orEmpty().contains("Lat Pulldown"))
        assertFalse(PROGRAM_TEMPLATES.flatMap { it.days }.flatMap { it.exercises }.any { it.name.orEmpty().contains(" or ") })
    }

    @Test fun `rest prescriptions distinguish heavy compounds moderate compounds isolation and core`() {
        val beginner = template("full_body_beginner_3x")
        val a = beginner.days[0].exercises
        val b = beginner.days[1].exercises
        assertEquals(180, b.single { it.name == "Deadlift" }.restSeconds)
        assertEquals(120, a.single { it.name == "Barbell Squat" }.restSeconds)
        assertEquals(60, b.single { it.name == "Lateral Raise" }.restSeconds)
        assertEquals(45, a.single { it.name == "Plank" }.restSeconds)
        assertTrue(PROGRAM_TEMPLATES.flatMap { it.days }.flatMap { it.exercises }.all { it.restSeconds in setOf(45, 60, 120, 180) })
        assertEquals(120, template("athletic_conditioning_program").days[1].exercises.single { it.name == "Running" }.restSeconds)
    }

    @Test fun `conversion preserves the curated prescription and stable template identity`() {
        assertEquals(32, PROGRAM_TEMPLATES.size)
        assertEquals(PROGRAM_TEMPLATES.size, PROGRAM_TEMPLATES.map { it.id }.distinct().size)
        PROGRAM_TEMPLATES.forEach { template ->
            val plan = template.toPlanObject()
            assertEquals(template.name, plan.name)
            assertEquals(template.days, plan.days)
            assertEquals(template.category, plan.goal)
        }
    }
}

