package com.ironlog.app.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.ironlog.app.ui.screens.cardio.contrastOn
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioControlContrastTest {
    @Test fun startAndGpsTextMeetContrastOnWhiteBlackAndMutedWaitingDisc() {
        for (background in listOf(Color.White, Color.Black, Color(0xFF8A8A8A))) {
            val foreground = contrastOn(background)
            val a = foreground.luminance().toDouble(); val b = background.luminance().toDouble()
            val ratio = (maxOf(a, b) + .05) / (minOf(a, b) + .05)
            assertTrue("Control glyph contrast below4.5:1 on $background: $ratio", ratio >= 4.5)
        }
    }
}
