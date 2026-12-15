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

enum class RulerPhase { IDLE, SETTING_P1, SETTING_P2 }

data class RulerLine(val start: Offset, val end: Offset)

data class PrecisionRulerState(
    val enabled: Boolean = false,
    val phase: RulerPhase = RulerPhase.IDLE,
    val point1: Offset? = null,
    val previewPoint: Offset? = null,
    val magnifierCenter: Offset? = null,
    val lines: List<RulerLine> = emptyList(),
)

class PrecisionRulerController {
    companion object {
        private const val FINE_MOVEMENT_FACTOR = 0.35f
        private const val MAGNIFIER_OFFSET_DP = 120f
    }

    private val _state = MutableStateFlow(PrecisionRulerState())
    val state: StateFlow<PrecisionRulerState> = _state.asStateFlow()

    private var lastFingerPosition: Offset? = null
    private var currentPoint: Offset? = null

    fun setEnabled(enabled: Boolean) {
        resetGesture()
        val current = _state.value
        _state.value = current.copy(
            enabled = enabled,
            phase = RulerPhase.IDLE,
            point1 = null,
            previewPoint = null,
            magnifierCenter = null,
        )
    }

    fun onBubbleTap() {
        val current = _state.value
        if (!current.enabled) return

        resetGesture()
        if (current.phase == RulerPhase.IDLE) {
            _state.value = current.copy(phase = RulerPhase.SETTING_P1)
        } else {
            _state.value = current.copy(
                phase = RulerPhase.IDLE,
                point1 = null,
                previewPoint = null,
                magnifierCenter = null,
            )
        }
    }

    fun undo() {
        val lines = _state.value.lines
        if (lines.isNotEmpty()) _state.value = _state.value.copy(lines = lines.dropLast(1))
    }

    fun handleTouchEvent(event: MotionEvent, density: Float): Boolean {
        val current = _state.value
        if (!current.enabled || current.phase == RulerPhase.IDLE) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onTouchDown(Offset(event.x, event.y))
            MotionEvent.ACTION_MOVE -> onTouchMove(Offset(event.x, event.y), density)
            MotionEvent.ACTION_UP -> onTouchUp(Offset(event.x, event.y), density)
            MotionEvent.ACTION_CANCEL -> cancelTouch()
        }
        return true
    }

    fun onTouchDown(point: Offset) {
        if (!isSettingPoint()) return
        lastFingerPosition = point
        currentPoint = point
        _state.value = _state.value.copy(
            previewPoint = point,
            magnifierCenter = null,
        )
    }

    fun onTouchMove(fingerPosition: Offset, density: Float) {
        if (!isSettingPoint()) return
        val previousFingerPosition = lastFingerPosition ?: return
        val point = currentPoint ?: return
        val adjustedPoint = Offset(
            point.x + (fingerPosition.x - previousFingerPosition.x) * FINE_MOVEMENT_FACTOR,
            point.y + (fingerPosition.y - previousFingerPosition.y) * FINE_MOVEMENT_FACTOR,
        )
        lastFingerPosition = fingerPosition
        currentPoint = adjustedPoint
        _state.value = _state.value.copy(
            previewPoint = adjustedPoint,
            magnifierCenter = Offset(
                fingerPosition.x,
                fingerPosition.y - MAGNIFIER_OFFSET_DP * density,
            ),
        )
    }

    fun onTouchUp(fingerPosition: Offset, density: Float) {
        if (!isSettingPoint()) return
        if (lastFingerPosition != null && currentPoint != null) {
            onTouchMove(fingerPosition, density)
        }

        val current = _state.value
        val point = currentPoint ?: current.previewPoint ?: fingerPosition
        resetGesture()
        when (current.phase) {
            RulerPhase.SETTING_P1 -> _state.value = current.copy(
                phase = RulerPhase.SETTING_P2,
                point1 = point,
                previewPoint = null,
                magnifierCenter = null,
            )
            RulerPhase.SETTING_P2 -> {
                val start = current.point1 ?: return
                _state.value = current.copy(
                    phase = RulerPhase.IDLE,
                    point1 = null,
                    previewPoint = null,
                    magnifierCenter = null,
                    lines = current.lines + RulerLine(start, point),
                )
            }
            RulerPhase.IDLE -> Unit
        }
    }

    fun cancelTouch() {
        resetGesture()
        _state.value = _state.value.copy(previewPoint = null, magnifierCenter = null)
    }

    private fun isSettingPoint() =
        _state.value.phase == RulerPhase.SETTING_P1 || _state.value.phase == RulerPhase.SETTING_P2

    private fun resetGesture() {
        lastFingerPosition = null
        currentPoint = null
    }
}
