package com.parakey.keyboard.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** Every symbol on the keyboard, drawn on one 24-unit grid with one line weight. Built once. */
internal object KeyIcons {
    private class Mark(val line: Path? = null, val solid: Path? = null)

    private fun path(build: Path.() -> Unit) = Path().apply(build)

    private val arrow = path {
        moveTo(12f, 4f); lineTo(19.4f, 11.8f); lineTo(15.6f, 11.8f); lineTo(15.6f, 18.2f)
        lineTo(8.4f, 18.2f); lineTo(8.4f, 11.8f); lineTo(4.6f, 11.8f); close()
    }

    private val marks = mapOf(
        KeyIcon.SHIFT to Mark(line = arrow),
        KeyIcon.SHIFTED to Mark(line = arrow, solid = arrow),
        KeyIcon.CAPS to Mark(line = path { addPath(arrow); moveTo(8.4f, 21.8f); lineTo(15.6f, 21.8f) }, solid = arrow),
        KeyIcon.BACKSPACE to Mark(line = path {
            moveTo(9.4f, 5.6f); lineTo(18.6f, 5.6f)
            arcTo(RectF(16.6f, 5.6f, 21f, 10f), -90f, 90f)
            lineTo(21f, 16.2f)
            arcTo(RectF(16.6f, 14f, 21f, 18.4f), 0f, 90f)
            lineTo(9.4f, 18.4f)
            quadTo(8.3f, 18.4f, 7.6f, 17.6f)
            lineTo(3.6f, 13f)
            quadTo(2.8f, 12f, 3.6f, 11f)
            lineTo(7.6f, 6.4f)
            quadTo(8.3f, 5.6f, 9.4f, 5.6f)
            close()
            moveTo(11.8f, 9.6f); lineTo(16.6f, 14.4f)
            moveTo(16.6f, 9.6f); lineTo(11.8f, 14.4f)
        }),
        KeyIcon.ENTER to Mark(line = path {
            moveTo(19.6f, 6f); lineTo(19.6f, 10.6f)
            arcTo(RectF(12.8f, 7.2f, 19.6f, 14f), 0f, 90f)
            lineTo(4.8f, 14f)
            moveTo(9.2f, 9.6f); lineTo(4.8f, 14f); lineTo(9.2f, 18.4f)
        }),
        KeyIcon.MIC to Mark(
            line = path {
                moveTo(5.6f, 11.2f)
                arcTo(RectF(5.6f, 4.8f, 18.4f, 17.6f), 180f, -180f)
                moveTo(12f, 17.6f); lineTo(12f, 21f)
            },
            solid = path { addRoundRect(8.9f, 2.6f, 15.1f, 14.4f, 3.1f, 3.1f, Path.Direction.CW) },
        ),
        KeyIcon.GEAR to Mark(line = path {
            // Six broad teeth round a hollow centre, so it can't be read as a brightness control.
            for (tooth in 0 until 6) for ((turn, r) in listOf(-19f to 6.9f, -11f to 9.6f, 11f to 9.6f, 19f to 6.9f)) {
                val a = Math.toRadians((tooth * 60 + turn).toDouble())
                val x = 12 + r * sin(a).toFloat()
                val y = 12 - r * cos(a).toFloat()
                if (isEmpty) moveTo(x, y) else lineTo(x, y)
            }
            close()
            addCircle(12f, 12f, 2.9f, Path.Direction.CW)
        }),
        KeyIcon.CLIP to Mark(line = path {
            moveTo(9f, 5f); lineTo(7.6f, 5f)
            quadTo(5.4f, 5f, 5.4f, 7.2f); lineTo(5.4f, 18.6f)
            quadTo(5.4f, 20.8f, 7.6f, 20.8f); lineTo(16.4f, 20.8f)
            quadTo(18.6f, 20.8f, 18.6f, 18.6f); lineTo(18.6f, 7.2f)
            quadTo(18.6f, 5f, 16.4f, 5f); lineTo(15f, 5f)
            addRoundRect(9f, 3f, 15f, 7f, 1.6f, 1.6f, Path.Direction.CW)
            moveTo(9f, 12f); lineTo(15f, 12f)
            moveTo(9f, 16f); lineTo(13f, 16f)
        }),
        KeyIcon.EMOJI to Mark(
            line = path {
                addCircle(12f, 12f, 9f, Path.Direction.CW)
                addArc(RectF(7.8f, 7.6f, 16.2f, 16.4f), 25f, 130f)
            },
            solid = path {
                addCircle(9f, 9.8f, 1.25f, Path.Direction.CW)
                addCircle(15f, 9.8f, 1.25f, Path.Direction.CW)
            },
        ),
    )

    /** [size] is the edge of the 24-unit square; [weight] is the line, both in pixels. */
    fun draw(canvas: Canvas, icon: KeyIcon, cx: Float, cy: Float, size: Float, weight: Float, paint: Paint) {
        val mark = marks[icon] ?: return
        val scale = size / 24f
        val saved = canvas.save()
        canvas.translate(cx - size / 2, cy - size / 2)
        canvas.scale(scale, scale)
        mark.solid?.let {
            paint.style = Paint.Style.FILL
            canvas.drawPath(it, paint)
        }
        mark.line?.let {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = weight / scale
            canvas.drawPath(it, paint)
        }
        paint.style = Paint.Style.FILL
        canvas.restoreToCount(saved)
    }
}
