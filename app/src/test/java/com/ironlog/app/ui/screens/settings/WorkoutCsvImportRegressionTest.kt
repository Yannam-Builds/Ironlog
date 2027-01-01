package com.ironlog.app.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutCsvImportRegressionTest {
    @Test fun ironLogExportHeadersAreAcceptedByTheCsvImporter() {
        val preview = buildImportPreview(
            "date,workout_name,exercise_name,set,weight_kg,reps,type\n2026-10-12,Push,Bench Press,1,100,8,normal",
            "strong_csv",
        )
        assertNull(preview.error)
        assertEquals(1, preview.validRows)
        assertEquals(1, preview.domainCounts["workouts"])
    }

    @Test fun reorderedColumnsAreParsedByTheirHeaderRatherThanPosition() {
        val preview = buildImportPreview(
            "Reps,Exercise Name,Date,Weight (lbs),Workout Name,Set Order\n8,Bench Press,2026-10-12,225,Push,1",
            "strong_csv",
        )
        assertNull(preview.error)
        assertEquals(1, preview.validRows)
    }

    @Test fun hevyStartTimeAndExerciseTitleHeadersAreAccepted() {
        val preview = buildImportPreview(
            "title,start_time,end_time,exercise_title,set_index,set_type,weight_lbs,reps\nPush,12 Oct 2026 10:00,12 Oct 2026 11:00,Bench Press,0,normal,225,8",
            "hevy_csv",
        )
        assertNull(preview.error)
        assertEquals(1, preview.validRows)
    }
}
