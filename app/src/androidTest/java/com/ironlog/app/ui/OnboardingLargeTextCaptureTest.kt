package com.ironlog.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.ui.context.ThemeProvider
import com.ironlog.app.ui.screens.OnboardingScreen
import com.ironlog.app.ui.screens.onboarding.OnboardingViewModel
import com.ironlog.app.ui.theme.IronLogThemes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Walks the guided setup at 1.3x font in a compact 360 x 720 dp viewport and saves one frame per page,
 * so large-text layouts can be reviewed on a real phone without changing its system font size.
 * Frames land in the app's external files under onboarding-large-text/.
 */
@RunWith(AndroidJUnit4::class)
class OnboardingLargeTextCaptureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun guidedSetupFitsCompactLargeTextViewport() {
        val viewModel = OnboardingViewModel()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                ThemeProvider(themeName = IronLogThemes.DEFAULT_THEME) {
                    MaterialTheme {
                        Box(Modifier.width(360.dp).height(720.dp)) {
                            OnboardingScreen(vm = viewModel, onComplete = { _, _ -> })
                        }
                    }
                }
            }
        }
        val outDir = File(
            InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
            "onboarding-large-text",
        ).apply { mkdirs() }

        val path = listOf(
            "01-welcome" to "Personalize setup",
            "02-profile" to "Continue as Athlete",
            "03-baseline" to "Continue",
            "04-progression" to "Continue",
            "05-schedule" to "Continue",
            "06-goal" to "Continue",
            "07-coaching" to "Continue with on-device coaching",
            "08-permissions" to "Continue",
            "09-starter-plan" to "Review recommended plan",
            "10-review" to null,
        )
        path.forEach { (name, action) ->
            compose.waitForIdle()
            save(compose.onRoot().captureToImage().asAndroidBitmap(), File(outDir, "$name.png"))
            if (action != null) {
                // Footer actions are pinned outside the scroller; inline footers (very large text) scroll.
                val node = visible(action)
                runCatching { node.performScrollTo() }
                node.performClick()
            }
        }
    }

    /** The pager can keep a neighbour composed while settling; act on the copy that is on screen. */
    private fun visible(label: String): SemanticsNodeInteraction {
        val matcher = hasText(label) and hasClickAction()
        val nodes = compose.onAllNodes(matcher)
        val count = nodes.fetchSemanticsNodes().size
        for (index in 0 until count) {
            val node = nodes[index]
            if (runCatching { node.assertExists(); node.fetchSemanticsNode().boundsInRoot.width > 0f }.getOrDefault(false) &&
                node.fetchSemanticsNode().boundsInRoot.left >= 0f
            ) return node
        }
        return nodes[0]
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
