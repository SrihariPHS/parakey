package com.parakey.keyboard.keyboard

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A rectangle whose corners ease into its sides instead of meeting them where a circle would end. */
internal fun Path.setSoftRect(l: Float, t: Float, r: Float, b: Float, radius: Float): Path {
    reset()
    val half = min(r - l, b - t) / 2
    val turn = min(radius, half)
    val reach = min(turn * 1.3f, half)
    // One curve per corner, through the same diagonal point as a circle of this radius.
    val pull = ((turn * 2.3431f - reach) / 3).coerceAtLeast(0f)
    moveTo(l + reach, t)
    lineTo(r - reach, t); cubicTo(r - pull, t, r, t + pull, r, t + reach)
    lineTo(r, b - reach); cubicTo(r, b - pull, r - pull, b, r - reach, b)
    lineTo(l + reach, b); cubicTo(l + pull, b, l, b - pull, l, b - reach)
    lineTo(l, t + reach); cubicTo(l, t + pull, l + pull, t, l + reach, t)
    close()
    return this
}

internal fun mix(from: Int, to: Int, amount: Float): Int {
    val k = amount.coerceIn(0f, 1f)
    fun part(shift: Int): Int {
        val a = from ushr shift and 0xFF
        return (a + ((to ushr shift and 0xFF) - a) * k + .5f).toInt() shl shift
    }
    return part(24) or part(16) or part(8) or part(0)
}

/** Where a lightly damped spring has got to, 0 to 1 with a slight overshoot, [ms] after release. */
internal fun spring(ms: Long, response: Float = 150f, damping: Float = .78f): Float {
    if (ms <= 0) return 0f
    if (ms > response * 3) return 1f
    val w = 2 * PI.toFloat() / response
    val wd = w * sqrt(1 - damping * damping)
    val t = ms.toFloat()
    return 1 - exp(-damping * w * t) * (cos(wd * t) + damping * w / wd * sin(wd * t))
}

internal fun easeOut(t: Float): Float = 1 - (1 - t.coerceIn(0f, 1f)).let { it * it * it }
