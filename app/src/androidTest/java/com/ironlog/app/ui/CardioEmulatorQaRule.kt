package com.ironlog.app.ui

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** Must be the OUTER rule, before an Activity or repository can be opened. */
internal class CardioEmulatorQaRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            check(context.packageName == "com.ironlogpro.app.debug") {
                "Cardio fixtures require the isolated QA application, never production"
            }
            check(Build.HARDWARE in setOf("ranchu", "goldfish")) {
                "These tests are emulator-only, including when a phone has the debug package"
            }
            base.evaluate()
        }
    }
}
