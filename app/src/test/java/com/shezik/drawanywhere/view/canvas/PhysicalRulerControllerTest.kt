package com.shezik.drawanywhere.view.canvas

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhysicalRulerControllerTest {
    @Test
    fun twoFingerTransformMovesAndRotatesWithoutChangingRulerScale() {
        val controller = PhysicalRulerController(pixelsPerInch = 254f)
        val transform = transformRulerGesture(
            startCenter = Offset(100f, 50f),
            startRotationDegrees = 0f,
            startCentroid = Offset(10f, 10f),
            startVector = Offset(10f, 0f),
            currentCentroid = Offset(20f, 30f),
            currentVector = Offset(0f, 10f),
        )

        assertEquals(Offset(110f, 70f), transform.center)
        assertEquals(90f, transform.rotationDegrees, 0.001f)
        assertEquals(3_000f, controller.pixelsPerCm * PhysicalRulerController.LENGTH_CM, 0.001f)
    }

    @Test
    fun calibrationIsClampedAndSavedForPersistence() {
        var savedFactor = 0f
        val controller = PhysicalRulerController(
            pixelsPerInch = 254f,
            onCalibrationSaved = { savedFactor = it },
        )

        controller.previewCalibrationFactor(3f)
        controller.saveCalibration()

        assertEquals(PhysicalRulerController.CALIBRATION_MAX, controller.state.value.calibrationFactor, 0.001f)
        assertEquals(PhysicalRulerController.CALIBRATION_MAX, savedFactor, 0.001f)
        assertTrue(controller.state.value.isCalibrated)
    }

    @Test
    fun viewportChangesKeepTheRulerVisibleAndCanBeRecentered() {
        val controller = PhysicalRulerController(pixelsPerInch = 160f)

        controller.initialize(width = 1000, height = 2000)
        controller.initialize(width = 2000, height = 1000)

        assertEquals(Offset(1000f, 550f), controller.state.value.center)
        controller.recenter()
        assertEquals(Offset(1000f, 550f), controller.state.value.center)
        assertEquals(0f, controller.state.value.rotationDegrees, 0f)
    }

    @Test
    fun touchFrameTracksTheRulerSize() {
        val controller = PhysicalRulerController(pixelsPerInch = 25.4f)
        controller.initialize(width = 1000, height = 1000)

        assertEquals(RulerFrame(350, 512, 650, 588), controller.touchFrame(1000, 1000, 1f))
        assertTrue(controller.containsRulerPoint(650f, 550f, 1f))
        assertFalse(controller.containsRulerPoint(500f, 590f, 1f))
    }
}
