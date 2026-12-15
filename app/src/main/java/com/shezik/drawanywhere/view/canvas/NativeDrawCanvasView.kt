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

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import com.shezik.drawanywhere.DrawController
import com.shezik.drawanywhere.DrawViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class NativeDrawCanvasView(
    context: Context,
    private val drawController: DrawController,
    private val viewModel: DrawViewModel,
    private val rulerController: PrecisionRulerController = PrecisionRulerController(),
    private val physicalRulerController: PhysicalRulerController =
        PhysicalRulerController(context.resources.displayMetrics.xdpi),
) : View(context) {

    companion object {
        private const val FRAME_INTERVAL_MS = 16L          // ~60fps
        private const val HUD_MARGIN_DP = 24f
        private const val HUD_BOTTOM_OFFSET_PX = 48f
        private const val HUD_PADDING_DP = 8f
        private const val HUD_TEXT_SIZE_SP = 18f
        private const val HUD_TEXT_COLOR = 0xCC_FFFFFF.toInt()
        private const val HUD_BG_COLOR = 0x80_000000.toInt()
    }

    // ── Touch input (delegated) ───────────────────────────────────

    private val touchHandler = CanvasTouchHandler(
        viewModel = viewModel,
        onInvalidate = { invalidate() },
        onTwoFingerDoubleTap = {
            if (viewModel.lockMode.value == LockMode.NONE) {
                viewModel.resetViewport(Offset(width / 2f, height / 2f))
            }
        },
        onTwoFingerTripleTap = {
            val lm = viewModel.lockMode.value
            when (lm) {
                LockMode.NONE -> viewModel.setViewport(CanvasViewport())
                LockMode.ZOOM -> viewModel.setViewport(CanvasViewport(zoom = viewModel.viewport.value.zoom))
                LockMode.ALL -> {}  // ignored
            }
        },
        onThreeFingerDoubleTap = { viewModel.toggleCanvasPassthrough() },
        onThreeFingerTripleTap = { viewModel.setCanvasVisibility(false) },
        fingerDrawingEnabled = { viewModel.uiState.value.fingerDrawingEnabled },
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (physicalRulerController.handleTouchEvent(event)) {
            invalidate()
            requestLayout()
            return true
        }
        if (rulerController.handleTouchEvent(event, context.resources.displayMetrics.density)) {
            invalidate()
            return true
        }
        return touchHandler.handleEvent(event)
    }

    // ── Hover (stylus/mouse size preview) ──────────────────────

    override fun onHoverEvent(event: MotionEvent): Boolean =
        touchHandler.handleEvent(event)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean =
        touchHandler.handleEvent(event)

    // ── Rendering ─────────────────────────────────────────────────

    private val pathPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }

    private val hudPaint = Paint().apply {
        color = HUD_TEXT_COLOR
        textSize = HUD_TEXT_SIZE_SP * context.resources.displayMetrics.density
        isAntiAlias = true
    }

    private val hudBgPaint = Paint().apply {
        color = HUD_BG_COLOR
        isAntiAlias = true
    }

    private val hoverPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }

    private val hoverFillPaint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val rulerLinePaint = Paint().apply {
        color = 0xFF80F4FF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        isAntiAlias = true
    }

    private val rulerShadowPaint = Paint().apply {
        color = 0xA0000000.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        isAntiAlias = true
    }

    private val rulerNodePaint = Paint().apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val magnifierBackgroundPaint = Paint().apply {
        color = 0xE61A252B.toInt()
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val magnifierBorderPaint = Paint().apply {
        color = 0xFF80F4FF.toInt()
        style = Paint.Style.STROKE
        isAntiAlias = true
    }

    private val physicalRulerBodyPaint = Paint().apply {
        color = 0xE8_E9D4A2.toInt()
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val physicalRulerBorderPaint = Paint().apply {
        color = 0xFF_463E2A.toInt()
        style = Paint.Style.STROKE
        isAntiAlias = true
    }

    private val physicalRulerTickPaint = Paint().apply {
        color = 0xFF_29271F.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        isAntiAlias = true
    }

    private val physicalRulerLabelPaint = Paint().apply {
        color = 0xFF_29271F.toInt()
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
    }

    private val touchableInsetsListener = ViewTreeObserver.OnComputeInternalInsetsListener { info ->
        if (physicalRulerController.state.value.enabled) {
            info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
            info.touchableRegion.set(
                physicalRulerController.touchableRegion(
                    width,
                    height,
                    context.resources.displayMetrics.density,
                )
            )
        } else {
            info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_FRAME)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val vp = viewModel.viewport.value

        drawController.removeExpiredStrokes(System.currentTimeMillis())

        canvas.save()
        canvas.translate(-vp.panX * vp.zoom, -vp.panY * vp.zoom)
        canvas.scale(vp.zoom, vp.zoom)

        for (stroke in drawController.strokeList) {
            stroke.render(canvas, pathPaint)
        }
        canvas.restore()

        drawPrecisionRuler(canvas)
        drawPhysicalRuler(canvas)

        // ── Hover size preview (screen space, constant border) ────
        touchHandler.hoverState?.let { state ->
            val config = viewModel.uiState.value.currentPenConfig

            val alpha = if (state.isFading) {
                val elapsed = System.currentTimeMillis() - state.fadeStartTimeMs - state.delayMs
                (1f - elapsed / state.fadeMs.toFloat()).coerceIn(0f, 1f)
            } else 1f

            if (alpha > 0f) {
                val penColor = config.color
                val penAlpha = config.alpha
                val rgb = penColor.toArgb() and 0x00FFFFFF
                val colorAlpha = (penColor.toArgb() ushr 24) and 0xFF

                val outlineAlpha = (alpha * (colorAlpha / 255f) * penAlpha * 255).toInt().coerceIn(0, 255)
                val fillAlpha = (outlineAlpha / 2).coerceIn(0, 255)

                hoverFillPaint.alpha = fillAlpha
                hoverFillPaint.color = rgb or (fillAlpha shl 24)
                hoverPaint.alpha = outlineAlpha
                hoverPaint.color = rgb or (outlineAlpha shl 24)

                val screenR = (config.width * vp.zoom - hoverPaint.strokeWidth) / 2f
                if (screenR > 0f) {
                    canvas.drawCircle(state.point.x, state.point.y, screenR, hoverFillPaint)
                    canvas.drawCircle(state.point.x, state.point.y, screenR, hoverPaint)
                }
            }

            if (state.isFading && alpha > 0f) {
                postInvalidateDelayed(FRAME_INTERVAL_MS)
            }
        }

        // ── Zoom HUD ─────────────────────────────────────────────
        val zoomPct = (vp.zoom * 100).toInt()
        val label = if (zoomPct == 100) "" else "${zoomPct}%"
        val lockIcon = when (viewModel.lockMode.value) {
            LockMode.NONE -> ""
            LockMode.ZOOM -> " 🔒🔍"
            LockMode.ALL -> " 🔒"
        }
        if (label.isNotEmpty() || viewModel.lockMode.value != LockMode.NONE) {
            val text = "$label$lockIcon"
            val density = context.resources.displayMetrics.density
            val pad = HUD_PADDING_DP * density
            val x = HUD_MARGIN_DP * density
            val y = height - HUD_BOTTOM_OFFSET_PX
            val fm = hudPaint.fontMetrics
            val rect = android.graphics.RectF(
                x - pad,
                y + fm.ascent - pad,
                x + hudPaint.measureText(text) + pad,
                y + fm.descent + pad
            )
            canvas.drawRoundRect(rect, pad, pad, hudBgPaint)
            canvas.drawText(text, x, y, hudPaint)
        }

        // Keep refreshing while ephemeral strokes are fading
        if (drawController.strokeList.any { it.penType.isEphemeral }) {
            postInvalidateDelayed(FRAME_INTERVAL_MS)
        }
    }

    private fun drawPhysicalRuler(canvas: Canvas) {
        val state = physicalRulerController.state.value
        if (!state.enabled || !state.initialized) return

        val density = context.resources.displayMetrics.density
        val pixelsPerCm = physicalRulerController.pixelsPerCm
        val halfLength = pixelsPerCm * PhysicalRulerController.LENGTH_CM / 2f
        val halfHeight = 28f * density
        physicalRulerBorderPaint.strokeWidth = 1f * density
        physicalRulerTickPaint.strokeWidth = 1f * density
        physicalRulerLabelPaint.textSize = 11f * density

        canvas.save()
        canvas.translate(state.center.x, state.center.y)
        canvas.rotate(state.rotationDegrees)

        val rulerRect = RectF(-halfLength, -halfHeight, halfLength, halfHeight)
        canvas.drawRoundRect(rulerRect, 5f * density, 5f * density, physicalRulerBodyPaint)
        canvas.drawRoundRect(rulerRect, 5f * density, 5f * density, physicalRulerBorderPaint)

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
                physicalRulerTickPaint,
            )
            if (millimeter % 10 == 0) {
                canvas.drawText(
                    (millimeter / 10).toString(),
                    x,
                    halfHeight - 7f * density,
                    physicalRulerLabelPaint,
                )
            }
        }
        canvas.restore()
    }

    private fun drawPrecisionRuler(canvas: Canvas) {
        val state = rulerController.state.value
        if (!state.enabled) return

        val density = context.resources.displayMetrics.density
        rulerLinePaint.strokeWidth = 1.5f * density
        rulerShadowPaint.strokeWidth = 3.5f * density
        magnifierBorderPaint.strokeWidth = 1.5f * density

        state.lines.forEach { drawRulerLine(canvas, it.start, it.end, density, alpha = 1f) }
        when (state.phase) {
            RulerPhase.SETTING_P1 -> state.previewPoint?.let {
                canvas.drawCircle(it.x, it.y, 3f * density, rulerNodePaint)
            }
            RulerPhase.SETTING_P2 -> {
                val start = state.point1
                val end = state.previewPoint
                if (start != null && end != null) drawRulerLine(canvas, start, end, density, alpha = 0.9f)
            }
            RulerPhase.IDLE -> Unit
        }

        state.magnifierCenter?.let { center ->
            val radius = 44f * density
            canvas.drawCircle(center.x, center.y, radius, magnifierBackgroundPaint)
            canvas.drawCircle(center.x, center.y, radius, magnifierBorderPaint)
            canvas.drawLine(center.x - 12f * density, center.y, center.x + 12f * density, center.y, rulerLinePaint)
            canvas.drawLine(center.x, center.y - 12f * density, center.x, center.y + 12f * density, rulerLinePaint)
            canvas.drawCircle(center.x, center.y, 2f * density, rulerNodePaint)
        }
    }

    private fun drawRulerLine(
        canvas: Canvas,
        start: Offset,
        end: Offset,
        density: Float,
        alpha: Float,
    ) {
        val colorAlpha = (255 * alpha).toInt().coerceIn(0, 255)
        rulerLinePaint.alpha = colorAlpha
        rulerShadowPaint.alpha = (colorAlpha * 0.55f).toInt()
        rulerNodePaint.alpha = colorAlpha

        canvas.drawLine(start.x, start.y, end.x, end.y, rulerShadowPaint)
        canvas.drawLine(start.x, start.y, end.x, end.y, rulerLinePaint)
        val nodeRadius = 3f * density
        canvas.drawCircle(start.x, start.y, nodeRadius, rulerNodePaint)
        canvas.drawCircle(end.x, end.y, nodeRadius, rulerNodePaint)

        val dx = end.x - start.x
        val dy = end.y - start.y
        val length = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (length > 0f) {
            val midpointX = (start.x + end.x) / 2f
            val midpointY = (start.y + end.y) / 2f
            val halfTick = 4f * density
            val perpendicularX = -dy / length * halfTick
            val perpendicularY = dx / length * halfTick
            canvas.drawLine(
                midpointX - perpendicularX,
                midpointY - perpendicularY,
                midpointX + perpendicularX,
                midpointY + perpendicularY,
                rulerLinePaint,
            )
        }
        rulerLinePaint.alpha = 255
        rulerShadowPaint.alpha = 0xA0
        rulerNodePaint.alpha = 255
    }

    // ── Viewport observation (for HUD updates) ────────────────────

    private var viewportScope: CoroutineScope? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnComputeInternalInsetsListener(touchableInsetsListener)
        viewportScope = CoroutineScope(Dispatchers.Main).apply {
            launch { viewModel.viewport.collect { invalidate() } }
            launch { viewModel.lockMode.collect { invalidate() } }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (viewTreeObserver.isAlive) {
            viewTreeObserver.removeOnComputeInternalInsetsListener(touchableInsetsListener)
        }
        viewportScope?.cancel()
        removeCallbacks(null)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        physicalRulerController.initialize(w, h)
    }

}
