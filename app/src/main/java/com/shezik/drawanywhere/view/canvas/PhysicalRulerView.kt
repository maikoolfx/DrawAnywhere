/*
DrawAnywhere: An Android application that lets you draw on top of other apps.
Copyright (C) 2025-2026 shezik

This program is free software: you can redistribute it and/or modify it under the
terms of the GNU Affero General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>.
*/

package com.shezik.drawanywhere.view.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

class PhysicalRulerView(
    context: Context,
    private val controller: PhysicalRulerController,
) : View(context) {
    private var windowX = 0
    private var windowY = 0
    private var ignoreGesture = false

    private val bodyPaint = Paint().apply {
        color = 0xE8_E9D4A2.toInt()
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val borderPaint = Paint().apply {
        color = 0xFF_463E2A.toInt()
        style = Paint.Style.STROKE
        isAntiAlias = true
    }

    private val tickPaint = Paint().apply {
        color = 0xFF_29271F.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        isAntiAlias = true
    }

    private val labelPaint = Paint().apply {
        color = 0xFF_29271F.toInt()
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
    }

    fun setWindowOrigin(x: Int, y: Int) {
        windowX = x
        windowY = y
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val state = controller.state.value
        if (!state.enabled || !state.initialized) return

        val density = resources.displayMetrics.density
        val pixelsPerCm = controller.pixelsPerCm
        val halfLength = pixelsPerCm * PhysicalRulerController.LENGTH_CM / 2f
        val halfHeight = 28f * density
        borderPaint.strokeWidth = 1f * density
        tickPaint.strokeWidth = 1f * density
        labelPaint.textSize = 11f * density

        canvas.save()
        canvas.translate(-windowX.toFloat(), -windowY.toFloat())
        canvas.translate(state.center.x, state.center.y)
        canvas.rotate(state.rotationDegrees)

        val rulerRect = RectF(-halfLength, -halfHeight, halfLength, halfHeight)
        canvas.drawRoundRect(rulerRect, 5f * density, 5f * density, bodyPaint)
        canvas.drawRoundRect(rulerRect, 5f * density, 5f * density, borderPaint)

        val millimeterStep = pixelsPerCm / 10f
        for (millimeter in 0..300) {
            val x = -halfLength + millimeter * millimeterStep
            val tickLength = when {
                millimeter % 10 == 0 -> 20f * density
                millimeter % 5 == 0 -> 14f * density
                else -> 8f * density
            }
            canvas.drawLine(
                x,
                -halfHeight + 3f * density,
                x,
                -halfHeight + (3f * density) + tickLength,
                tickPaint,
            )
            if (millimeter % 10 == 0) {
                canvas.drawText(
                    (millimeter / 10).toString(),
                    x,
                    halfHeight - 7f * density,
                    labelPaint,
                )
            }
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            ignoreGesture = !controller.containsRulerPoint(
                event.x + windowX,
                event.y + windowY,
                resources.displayMetrics.density,
            )
        } else if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            val index = event.actionIndex
            if (!controller.containsRulerPoint(
                    event.getX(index) + windowX,
                    event.getY(index) + windowY,
                    resources.displayMetrics.density,
                )
            ) {
                return true
            }
        }

        if (ignoreGesture) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                ignoreGesture = false
            }
            return true
        }

        val handled = controller.handleTouchEvent(event, windowX.toFloat(), windowY.toFloat())
        if (handled) invalidate()
        return handled
    }
}
