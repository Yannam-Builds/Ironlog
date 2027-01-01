package com.ironlog.app.ui.screens.history

import androidx.compose.runtime.saveable.Saver
import com.ironlog.app.ui.model.HistoryEntry
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** Save the exact optimistic baseline along with the selected route across recreation. */
internal val historyEditJson = Json { allowSpecialFloatingPointValues = true }
internal val HistoryEditSelectionSaver = Saver<HistoryEntry?, String>(
    save = { entry -> entry?.let { historyEditJson.encodeToString(it) } },
    restore = { raw -> runCatching { historyEditJson.decodeFromString<HistoryEntry>(raw) }.getOrNull() },
)
