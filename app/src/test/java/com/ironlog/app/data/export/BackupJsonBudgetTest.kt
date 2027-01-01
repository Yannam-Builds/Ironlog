package com.ironlog.app.data.export

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupJsonBudgetTest {
    @Test fun unicodeAndEscapesAreBoundedWithoutFullSerialization() {
        val payload = JSONObject().put("text", "quotes\" newline\n \uD83D\uDE00 \u2028 / 日本語")
        val size = payload.toString().toByteArray(Charsets.UTF_8).size.toLong()
        requireBackupJsonFits(payload, size * 2)
        assertThrows(BackupLimitExceededException::class.java) { requireBackupJsonFits(payload, size / 2) }
    }
    @Test fun rowBudgetRejectsBeforeAnUnboundedEntityListCanBeAllocated() {
        val budget = BackupPointHeapBudget(1024)
        budget.add("id", "sample", "session", "ACCEPTED")
        assertThrows(BackupLimitExceededException::class.java) { budget.add("id2", "sample2", "session", "ACCEPTED") }
    }
}
