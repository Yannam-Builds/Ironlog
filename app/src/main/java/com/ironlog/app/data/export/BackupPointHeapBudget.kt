package com.ironlog.app.data.export

/**
 * Conservative retained-row allowance: entities, four UTF-16 strings, validation sets and sort refs.
 * At most half the VM heap belongs to decoded cardio; the rest is reserved for input/UI/restore data.
 * The opt-in host scale benchmark calibrates this estimate. Android acceptance remains a field gate.
 */
internal class BackupPointHeapBudget(private val limit: Long = Runtime.getRuntime().maxMemory() / 2) {
    private var estimated = 0L
    fun add(identity: String, sampleIdentity: String, sessionUid: String, quality: String) {
        estimated += 512L + 2L * (identity.length.toLong() + sampleIdentity.length + sessionUid.length + quality.length)
        if (estimated > limit) throw BackupLimitExceededException()
    }
}

/** Leave room for UTF-8 buffers, the decoded string and the legacy JSON tree before entity decode. */
internal fun supportedJsonBackupDocumentBytes(): Int = minOf(
    MAX_JSON_BACKUP_DOCUMENT_BYTES.toLong(), Runtime.getRuntime().maxMemory() / 8
).coerceAtLeast(1).toInt()
