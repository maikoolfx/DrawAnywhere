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

import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.cos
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

    fun handleTouchEvent(event: MotionEvent): Boolean {
        if (!_state.value.enabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginSinglePointer(event, 0)
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) beginTwoPointerGesture(event)
            }
            MotionEvent.ACTION_MOVE -> updateGesture(event)
            MotionEvent.ACTION_POINTER_UP -> switchToRemainingPointer(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> resetGesture()
        }
        return true
    }

    fun touchableRegion(width: Int, height: Int, density: Float): Region {
        val current = _state.value
        val halfLength = pixelsPerCm * LENGTH_CM / 2f
        val halfHeight = TOUCH_HALF_HEIGHT_DP * density
        val radians = Math.toRadians(current.rotationDegrees.toDouble())
        val cosAngle = cos(radians).toFloat()
        val sinAngle = sin(radians).toFloat()
        val path = Path()
        val corners = listOf(
            -halfLength to -halfHeight,
            halfLength to -halfHeight,
            halfLength to halfHeight,
            -halfLength to halfHeight,
        ).map { (x, y) ->
            Offset(
                current.center.x + x * cosAngle - y * sinAngle,
                current.center.y + x * sinAngle + y * cosAngle,
            )
        }
        path.moveTo(corners.first().x, corners.first().y)
        corners.drop(1).forEach { path.lineTo(it.x, it.y) }
        path.close()

        return Region().apply {
            setPath(path, Region(Rect(0, 0, width, height)))
        }
    }

    private fun beginSinglePointer(event: MotionEvent, index: Int) {
        firstPointerId = event.getPointerId(index)
        secondPointerId = -1
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
        startPointer = Offset(event.getX(index), event.getY(index))
    }

    private fun beginTwoPointerGesture(event: MotionEvent) {
        val firstIndex = 0
        val secondIndex = event.actionIndex
        firstPointerId = event.getPointerId(firstIndex)
        secondPointerId = event.getPointerId(secondIndex)
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
        val first = Offset(event.getX(firstIndex), event.getY(firstIndex))
        val second = Offset(event.getX(secondIndex), event.getY(secondIndex))
        startCentroid = Offset((first.x + second.x) / 2f, (first.y + second.y) / 2f)
        startVector = second - first
    }

    private fun updateGesture(event: MotionEvent) {
        val firstIndex = event.findPointerIndex(firstPointerId)
        if (firstIndex < 0) return

        val secondIndex = event.findPointerIndex(secondPointerId)
        if (secondPointerId != -1 && secondIndex >= 0) {
            val first = Offset(event.getX(firstIndex), event.getY(firstIndex))
            val second = Offset(event.getX(secondIndex), event.getY(secondIndex))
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
            val pointer = Offset(event.getX(firstIndex), event.getY(firstIndex))
            _state.value = _state.value.copy(center = startCenter + (pointer - startPointer))
        }
    }

    private fun switchToRemainingPointer(event: MotionEvent) {
        val liftedId = event.getPointerId(event.actionIndex)
        if (liftedId != firstPointerId && liftedId != secondPointerId) return

        val remainingIndex = (0 until event.pointerCount).firstOrNull {
            it != event.actionIndex
        } ?: return
        firstPointerId = event.getPointerId(remainingIndex)
        secondPointerId = -1
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
        startPointer = Offset(event.getX(remainingIndex), event.getY(remainingIndex))
    }

    private fun resetGesture() {
        firstPointerId = -1
        secondPointerId = -1
        startCenter = _state.value.center
        startRotationDegrees = _state.value.rotationDegrees
    }
}
