package com.ironlog.app.data.export

import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_ENCRYPTED_BACKUP_BYTES = 64 * 1024 * 1024

/** Conservative UTF-8 JSON bound, without materializing a second complete document string. */
internal fun requireBackupJsonFits(value: Any?, limit: Long = MAX_JSON_BACKUP_DOCUMENT_BYTES.toLong()) {
    var bytes = 0L
    fun add(count: Long) { bytes += count; if (bytes > limit) throw BackupLimitExceededException() }
    fun quoted(text: String) {
        add(2)
        var index = 0
        while (index < text.length) {
            val ch = text[index++]
            when {
                ch == '"' || ch == '\\' || ch == '/' -> add(2)
                ch.code < 32 || ch == '\u2028' || ch == '\u2029' -> add(6)
                Character.isHighSurrogate(ch) && index < text.length && Character.isLowSurrogate(text[index]) -> { index++; add(4) }
                Character.isSurrogate(ch) -> add(1)
                ch.code < 128 -> add(1)
                ch.code < 2048 -> add(2)
                else -> add(3)
            }
        }
    }
    fun visit(item: Any?, depth: Int) {
        if (depth > 64) throw BackupLimitExceededException()
        when (item) {
            is JSONObject -> {
                add(2); val keys = item.keys(); var first = true
                while (keys.hasNext()) {
                    if (!first) add(1); first = false
                    val key = keys.next(); quoted(key); add(1); visit(item.get(key), depth + 1)
                }
            }
            is JSONArray -> { add(2); for (i in 0 until item.length()) { if (i > 0) add(1); visit(item.get(i), depth + 1) } }
            is String -> quoted(item)
            is Number, is Boolean -> add(item.toString().length.toLong())
            else -> add(4)
        }
    }
    visit(value, 0)
}
