/*
DrawAnywhere: An Android application that lets you draw on top of other apps.
Copyright (C) 2025-2026 shezik

This program is free software: you can redistribute it and/or modify it under the
terms of the GNU Affero General Public License as published by the Free Software
Foundation, either version 3 of the License, or any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>.
*/

package com.shezik.drawanywhere.view.canvas

import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

data class PhysicalRulerState(
    val enabled: Boolean = false,
    val initialized: Boolean = false,
    val center: Offset = Offset.Zero,
    val rotationDegrees: Float = 0f,
    val calibrationFactor: Float = 1f,
    val isCalibrated: Boolean = false,
)

data class RulerTransform(val center: Offset, val rotationDegrees: Float)

data class RulerFrame(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

internal fun transformRulerGesture(
    startCenter: Offset,
    startRotationDegrees: Float,
    startCentroid: Offset,
    startVector: Offset,
    currentCentroid: Offset,
    currentVector: Offset,
): RulerTransform {
    val startAngle = Math.toDegrees(atan2(startVector.y, startVector.x).toDouble()).toFloat()
    val currentAngle = Math.toDegrees(atan2(currentVector.y, currentVector.x).toDouble()).toFloat()
    val rotationDelta = normalizeDegrees(currentAngle - startAngle)
    return RulerTransform(
        center = startCenter + (currentCentroid - startCentroid),
        rotationDegrees = normalizeDegrees(startRotationDegrees + rotationDelta),
    )
}

private fun normalizeDegrees(degrees: Float): Float = ((degrees + 180f) % 360f + 360f) % 360f - 180f

class PhysicalRulerController(
    pixelsPerInch: Float,
    initialCalibrationFactor: Float = 1f,
    initiallyCalibrated: Boolean = false,
    private val onCalibrationSaved: (Float) -> Unit = {},
) {
    companion object {
        const val LENGTH_CM = 30f
        const val CALIBRATION_MIN = 0.5f
        const val CALIBRATION_MAX = 2f
        private const val CM_PER_INCH = 2.54f
        private const val TOUCH_HALF_HEIGHT_DP = 38f
    }

    private val basePixelsPerCm = (pixelsPerInch.takeIf { it.isFinite() && it > 0f } ?: 160f) / CM_PER_INCH
    private val _state = MutableStateFlow(
        PhysicalRulerState(
            calibrationFactor = initialCalibrationFactor.coerceIn(CALIBRATION_MIN, CALIBRATION_MAX),
            isCalibrated = initiallyCalibrated,
        )
    )
    val state: StateFlow<PhysicalRulerState> = _state.asStateFlow()
    val pixelsPerCm: Float get() = basePixelsPerCm * _state.value.calibrationFactor

    private var firstPointerId = -1
    private var secondPointerId = -1
    private var startCenter = Offset.Zero
    private var startRotationDegrees = 0f
    private var startPointer = Offset.Zero
    private var startCentroid = Offset.Zero
    private var startVector = Offset.Zero
    private var viewportWidth = 0
    private var viewportHeight = 0

    fun setEnabled(enabled: Boolean) {
        resetGesture()
        _state.value = _state.value.copy(enabled = enabled)
    }

    fun initialize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val current = _state.value
        val center = if (current.initialized && viewportWidth > 0 && viewportHeight > 0) {
            Offset(
                current.center.x * width / viewportWidth,
                current.center.y * height / viewportHeight,
            )
        } else {
            Offset(width / 2f, height * 0.55f)
        }
        viewportWidth = width
        viewportHeight = height
        _state.value = _state.value.copy(
            initialized = true,
            center = center,
        )
    }

    fun recenter() {
        if (viewportWidth <= 0 || viewportHeight <= 0) return
        _state.value = _state.value.copy(
            center = Offset(viewportWidth / 2f, viewportHeight * 0.55f),
            rotationDegrees = 0f,
        )
    }

    fun touchFrame(width: Int, height: Int, density: Float): RulerFrame {
        if (width <= 0 || height <= 0) return RulerFrame(0, 0, 1, 1)

        val halfLength = pixelsPerCm * LENGTH_CM / 2f
        val halfHeight = TOUCH_HALF_HEIGHT_DP * density
        val radians = Math.toRadians(_state.value.rotationDegrees.toDouble())
        val cosAngle = cos(radians).toFloat()
        val sinAngle = sin(radians).toFloat()
        val extentX = abs(cosAngle) * halfLength + abs(sinAngle) * halfHeight
        val extentY = abs(sinAngle) * halfLength + abs(cosAngle) * halfHeight
        val center = _state.value.center
        val left = floor(center.x - extentX).toInt().coerceIn(0, width - 1)
        val top = floor(center.y - extentY).toInt().coerceIn(0, height - 1)
        val right = ceil(center.x + extentX).toInt().coerceIn(left + 1, width)
        val bottom = ceil(center.y + extentY).toInt().coerceIn(top + 1, height)
        return RulerFrame(left, top, right, bottom)
    }

    fun containsRulerPoint(x: Float, y: Float, density: Float): Boolean {
        val current = _state.value
        val radians = Math.toRadians(current.rotationDegrees.toDouble())
        val cosAngle = cos(radians).toFloat()
        val sinAngle = sin(radians).toFloat()
        val dx = x - current.center.x
        val dy = y - current.center.y
        val localX = dx * cosAngle + dy * sinAngle
        val localY = -dx * sinAngle + dy * cosAngle
        return abs(localX) <= pixelsPerCm * LENGTH_CM / 2f &&
            abs(localY) <= TOUCH_HALF_HEIGHT_DP * density
    }

    fun previewCalibrationFactor(factor: Float) {
        _state.value = _state.value.copy(
            calibrationFactor = factor.coerceIn(CALIBRATION_MIN, CALIBRATION_MAX),
        )
    }

    fun saveCalibration() {
        val factor = _state.value.calibrationFactor
        _state.value = _state.value.copy(isCalibrated = true)
        onCalibrationSaved(factor)
    }

    fun handleTouchEvent(event: MotionEvent, windowX: Float = 0f, windowY: Float = 0f): Boolean {
        if (!_state.value.enabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginSinglePointer(event, 0, windowX, windowY)
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) beginTwoPointerGesture(event, windowX, windowY)
            }
            MotionEvent.ACTION_MOVE -> updateGesture(event, windowX, windowY)
            MotionEvent.ACTION_POINTER_UP -> switchToRemainingPointer(event, windowX, windowY)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> resetGesture()
        }
        return true
    }

    private fun beginSinglePointer(event: MotionEvent, index: Int, windowX: Float, windowY: Float) {
        firstPointerId = event.getPointerId(index)
        secondPointerId = -1
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
        startPointer = point(event, index, windowX, windowY)
    }

    private fun beginTwoPointerGesture(event: MotionEvent, windowX: Float, windowY: Float) {
        val firstIndex = 0
        val secondIndex = event.actionIndex
        firstPointerId = event.getPointerId(firstIndex)
        secondPointerId = event.getPointerId(secondIndex)
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
        val first = point(event, firstIndex, windowX, windowY)
        val second = point(event, secondIndex, windowX, windowY)
        startCentroid = Offset((first.x + second.x) / 2f, (first.y + second.y) / 2f)
        startVector = second - first
    }

    private fun updateGesture(event: MotionEvent, windowX: Float, windowY: Float) {
        val firstIndex = event.findPointerIndex(firstPointerId)
        if (firstIndex < 0) return

        val secondIndex = event.findPointerIndex(secondPointerId)
        if (secondPointerId != -1 && secondIndex >= 0) {
            val first = point(event, firstIndex, windowX, windowY)
            val second = point(event, secondIndex, windowX, windowY)
            val centroid = Offset((first.x + second.x) / 2f, (first.y + second.y) / 2f)
            val transform = transformRulerGesture(
                startCenter = startCenter,
                startRotationDegrees = startRotationDegrees,
                startCentroid = startCentroid,
                startVector = startVector,
                currentCentroid = centroid,
                currentVector = second - first,
            )
            _state.value = _state.value.copy(
                center = transform.center,
                rotationDegrees = transform.rotationDegrees,
            )
        } else {
            val pointer = point(event, firstIndex, windowX, windowY)
            _state.value = _state.value.copy(center = startCenter + (pointer - startPointer))
        }
    }

    private fun switchToRemainingPointer(event: MotionEvent, windowX: Float, windowY: Float) {
        val liftedId = event.getPointerId(event.actionIndex)
        if (liftedId != firstPointerId && liftedId != secondPointerId) return

        val remainingIndex = (0 until event.pointerCount).firstOrNull {
            it != event.actionIndex
        } ?: return
        firstPointerId = event.getPointerId(remainingIndex)
        secondPointerId = -1
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
        startPointer = point(event, remainingIndex, windowX, windowY)
    }

    private fun point(event: MotionEvent, index: Int, windowX: Float, windowY: Float) =
        Offset(event.getX(index) + windowX, event.getY(index) + windowY)

    private fun resetGesture() {
        firstPointerId = -1
        secondPointerId = -1
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
    }
}
