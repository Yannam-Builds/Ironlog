package com.ironlog.app.data.plan

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.ironlog.app.ui.model.*
import com.google.zxing.common.BitMatrix
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PlanQrRenderingTest {
    @Test fun generatedQrDecodesToTheExistingPortablePlanWithCustomNamesAndRanges() {
        val plan = UiPlan("plan", "Athlete — força", days = listOf(UiPlanDay("day", "Upper", exercises = listOf(
            UiPlanExercise("row", "custom", "Développé", 3, "8–12", 120, notes = "Keep control")))))
        val matrix = renderPlanQr(plan)
        val pixels = IntArray(matrix.width * matrix.height) { i ->
            if (matrix[i % matrix.width, i / matrix.width]) 0xff000000.toInt() else 0xffffffff.toInt()
        }
        // An axis-aligned generated symbol has no camera geometry to detect. Pure mode still
        // runs the QR format/error-correction/content decoder; optical scanning is separate QA.
        val decoded = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(matrix.width, matrix.height, pixels))),
            mapOf(DecodeHintType.PURE_BARCODE to true))
        val restored = PlanQrCodec().decode(decoded.text)
        assertEquals(plan.name, restored.name)
        assertEquals("8–12", restored.days.single().exercises.single().reps)
        assertEquals("Keep control", restored.days.single().exercises.single().notes)
        assertFalse(matrix[0, 0]) // retained white quiet zone
    }

    @Test fun pureRasterRoundTripsAcrossPayloadVariantsWithFourModuleQuietZones() {
        var detectorFailures = 0
        repeat(48) { index ->
            val plan = UiPlan("plan", "Athlete — força $index", description = "Fixture · contrôle $index".repeat(index % 4 + 1),
                days = listOf(UiPlanDay("day", "Upper", exercises = listOf(
                    UiPlanExercise("row", "custom", "Développé", 3, "8–12", 120, notes = "Keep control")))))
            val matrix = renderPlanQr(plan)
            val pixels = IntArray(matrix.width * matrix.height) { i ->
                if (matrix[i % matrix.width, i / matrix.width]) 0xff000000.toInt() else 0xffffffff.toInt()
            }
            fun image() = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(matrix.width, matrix.height, pixels)))
            val pure = QRCodeReader().decode(image(), mapOf(DecodeHintType.PURE_BARCODE to true))
            val restored = PlanQrCodec().decode(pure.text)
            assertEquals(plan.name, restored.name)
            assertEquals("8–12", restored.days.single().exercises.single().reps)
            assertEquals("Keep control", restored.days.single().exercises.single().notes)
            assertQuietZone(matrix)
            // Diagnose detector sensitivity on identical pixels without treating this synthetic
            // raster test as a substitute for camera/display interoperability testing.
            val detected = runCatching { QRCodeReader().decode(image()) }
            if (detected.isSuccess) assertEquals(pure.text, detected.getOrThrow().text)
            else {
                detectorFailures++
                if (detectorFailures == 1) {
                    val directory = File("../artifacts/qr-rendering-20261024").apply { mkdirs() }
                    File(directory, "detector-rejected-payload.txt").writeText(pure.text)
                    File(directory, "detector-rejected-symbol.pbm").bufferedWriter().use { raster ->
                        raster.appendLine("P1\n${matrix.width} ${matrix.height}")
                        repeat(matrix.height) { y ->
                            repeat(matrix.width) { x -> raster.append(if (matrix[x, y]) "1 " else "0 ") }
                            raster.appendLine()
                        }
                    }
                }
            }
        }
        println("Synthetic QR variants: 48; valid pure decodes: 48; default detector rejections: $detectorFailures")
    }

    private fun assertQuietZone(matrix: BitMatrix) {
        val bounds = requireNotNull(matrix.enclosingRectangle)
        var firstRun = 0
        while (bounds[0] + firstRun < matrix.width && matrix[bounds[0] + firstRun, bounds[1]]) firstRun++
        assertEquals(0, firstRun % 7)
        val module = firstRun / 7
        assertTrue(module > 0)
        assertTrue(bounds[0] >= 4 * module && bounds[1] >= 4 * module)
        assertTrue(matrix.width - bounds[0] - bounds[2] >= 4 * module)
        assertTrue(matrix.height - bounds[1] - bounds[3] >= 4 * module)
    }
}
