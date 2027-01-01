package com.ironlog.app.data.repository

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreFingerprintNumericTest {
    @Test fun serializationPreservesFingerprintAcrossEquivalentNumberTypes() {
        val before = JSONObject().put("data", JSONObject().put("values", JSONArray(listOf(0.0, -0.0, 1000.0, .125))))
        assertEquals(backupFingerprint(before), backupFingerprint(JSONObject(before.toString())))
    }
}
