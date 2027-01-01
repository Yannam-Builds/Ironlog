package com.ironlog.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.ironlog.app.ui.screens.settings.LocalBackupPicker
import com.ironlog.app.ui.screens.settings.LocalBackupPreview
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalBackupPickerInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun ninthBackupCanBeSelectedAndRestored() {
        val files = (1..9).map { File("backup-$it.json") }
        var restored: LocalBackupPreview? = null
        compose.setContent {
            Column {
                LocalBackupPicker(files, { LocalBackupPreview(it, "backup data", "Backup preview") }) {
                    restored = it
                }
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
        compose.onNodeWithText(files.last().name).performClick()
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithText("Backup preview").assertExists() }.isSuccess
        }
        compose.onNodeWithText("Restore Selected Backup").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(files.last(), restored?.file) }
    }

    @Test fun latePreviewCannotReplaceNewSelectionAndInvalidBackupCannotRestore() {
        val first = File("first.json")
        val second = File("second.json")
        val invalid = File("invalid.json")
        val firstStarted = CompletableDeferred<Unit>()
        val finishFirst = CompletableDeferred<Unit>()
        val finishSecond = CompletableDeferred<Unit>()
        var restored: LocalBackupPreview? = null
        compose.setContent {
            Column {
                LocalBackupPicker(listOf(first, second, invalid), { file ->
                    when (file) {
                        first -> withContext(NonCancellable) {
                            firstStarted.complete(Unit)
                            finishFirst.await()
                            LocalBackupPreview(file, "first body", "First preview")
                        }
                        second -> {
                            finishSecond.await()
                            LocalBackupPreview(file, "second body", "Second preview")
                        }
                        else -> LocalBackupPreview(file, null, "Invalid backup")
                    }
                }) { restored = it }
            }
        }
        val restore = compose.onNodeWithText("Restore Selected Backup")
        try {
            compose.onNodeWithText(first.name).performClick()
            compose.waitUntil(5_000) { firstStarted.isCompleted }
            compose.onNodeWithText(second.name).performClick()
            restore.assertIsNotEnabled()
            finishSecond.complete(Unit)
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithText("Second preview").assertExists() }.isSuccess
            }
            finishFirst.complete(Unit)
            compose.waitForIdle()
            compose.onNodeWithText("First preview").assertDoesNotExist()
            restore.assertIsEnabled().performClick()
            compose.runOnIdle {
                assertEquals(second, restored?.file)
                assertEquals("second body", restored?.payload)
            }
            compose.onNodeWithText(invalid.name).performClick()
            compose.waitUntil(5_000) {
                runCatching { compose.onNodeWithText("Invalid backup").assertExists() }.isSuccess
            }
            restore.assertIsNotEnabled()
        } finally {
            finishFirst.complete(Unit)
            finishSecond.complete(Unit)
        }
    }
}
