package com.shezik.drawanywhere.view.canvas

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrecisionRulerControllerTest {
    @Test
    fun twoCompletedTouchesConfirmLineAndReturnToIdle() {
        val controller = PrecisionRulerController()
        controller.setEnabled(true)
        controller.onBubbleTap()
        controller.onTouchDown(Offset(10f, 20f))
        controller.onTouchUp(Offset(10f, 20f), 1f)

        assertEquals(RulerPhase.SETTING_P2, controller.state.value.phase)
        assertEquals(Offset(10f, 20f), controller.state.value.point1)

        controller.onTouchDown(Offset(50f, 60f))
        controller.onTouchUp(Offset(50f, 60f), 1f)

        assertEquals(RulerPhase.IDLE, controller.state.value.phase)
        assertEquals(listOf(RulerLine(Offset(10f, 20f), Offset(50f, 60f))), controller.state.value.lines)
    }

    @Test
    fun dragUsesFineMovementAndPlacesMagnifierAboveFinger() {
        val controller = PrecisionRulerController()
        controller.setEnabled(true)
        controller.onBubbleTap()
        controller.onTouchDown(Offset(0f, 0f))
        controller.onTouchMove(Offset(20f, 40f), density = 2f)

        assertEquals(Offset(7f, 14f), controller.state.value.previewPoint)
        assertEquals(Offset(20f, -200f), controller.state.value.magnifierCenter)
    }

    @Test
    fun bubbleCancelsUnconfirmedPointAndUndoRemovesOnlyLatestLine() {
        val controller = PrecisionRulerController()
        controller.setEnabled(true)
        controller.onBubbleTap()
        controller.onTouchDown(Offset(1f, 2f))
        controller.onTouchUp(Offset(1f, 2f), 1f)
        controller.onBubbleTap()

        assertEquals(RulerPhase.IDLE, controller.state.value.phase)
        assertNull(controller.state.value.point1)
        assertEquals(emptyList<RulerLine>(), controller.state.value.lines)

        controller.onBubbleTap()
        controller.onTouchDown(Offset(1f, 2f))
        controller.onTouchUp(Offset(1f, 2f), 1f)
        controller.onTouchDown(Offset(3f, 4f))
        controller.onTouchUp(Offset(3f, 4f), 1f)
        controller.onBubbleTap()
        controller.onTouchDown(Offset(5f, 6f))
        controller.onTouchUp(Offset(5f, 6f), 1f)
        controller.onTouchDown(Offset(7f, 8f))
        controller.onTouchUp(Offset(7f, 8f), 1f)

        controller.undo()
        assertEquals(listOf(RulerLine(Offset(1f, 2f), Offset(3f, 4f))), controller.state.value.lines)
    }
}
