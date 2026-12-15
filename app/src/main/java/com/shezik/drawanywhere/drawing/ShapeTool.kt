package com.shezik.drawanywhere.drawing

import androidx.compose.ui.geometry.Offset
import com.shezik.drawanywhere.model.DrawAction
import com.shezik.drawanywhere.model.PenType
import com.shezik.drawanywhere.model.Stroke

/**
 * Two-point shapes replace the second point on move and finalize their geometry.
 */
class ShapeTool(private val ctx: ToolContext) : StrokeTool {

    override fun onStart(point: Offset) {
        ctx.strokes.add(Stroke(
            _points = mutableListOf(point, point),
            color = ctx.penConfig.color,
            width = ctx.penConfig.width,
            alpha = ctx.penConfig.alpha,
            penType = ctx.penConfig.penType,
        ))
    }

    override fun onMove(point: Offset) {
        ctx.strokes.lastOrNull()?.let { it._points[1] = point }
    }

    override fun onFinish() {
        val stroke = ctx.strokes.lastOrNull() ?: return
        val p0 = stroke._points[0]; val p1 = stroke._points[1]
        if (stroke.penType == PenType.Line) {
            if (kotlin.math.hypot((p1.x - p0.x).toDouble(), (p1.y - p0.y).toDouble()) < 4.0) {
                ctx.strokes.removeAt(ctx.strokes.lastIndex)
                return
            }
            ctx.pushUndo(DrawAction.AddStroke(stroke))
            ctx.notifyChanged()
            return
        }

        val left = minOf(p0.x, p1.x); val top = minOf(p0.y, p1.y)
        val right = maxOf(p0.x, p1.x); val bottom = maxOf(p0.y, p1.y)
        val tooSmall = if (stroke.penType == PenType.Triangle) {
            right - left < 4f || bottom - top < 4f
        } else {
            right - left < 4f && bottom - top < 4f
        }
        if (tooSmall) {
            ctx.strokes.removeAt(ctx.strokes.lastIndex)
            return
        }
        stroke._points[0] = Offset(left, top)
        stroke._points[1] = Offset(right, bottom)
        ctx.pushUndo(DrawAction.AddStroke(stroke))
        ctx.notifyChanged()
    }
}
