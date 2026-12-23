package com.parakey.keyboard.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.parakey.keyboard.R

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(value: Int): Int = dp(value.toFloat())
fun Context.sp(value: Float): Float = value * resources.displayMetrics.scaledDensity

fun colorWithAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

fun roundedDrawable(
    context: Context,
    color: Int,
    radiusDp: Float,
    strokeColor: Int? = null,
    strokeWidthDp: Float = 0f,
): GradientDrawable {
    val drawable = GradientDrawable()
    drawable.shape = GradientDrawable.RECTANGLE
    drawable.cornerRadius = context.dp(radiusDp).toFloat()
    drawable.setColor(color)
    if (strokeColor != null && strokeWidthDp > 0f) {
        drawable.setStroke(context.dp(strokeWidthDp).coerceAtLeast(1), strokeColor)
    }
    return drawable
}

fun rippleDrawable(background: GradientDrawable, rippleColor: Int = 0x3312B886): RippleDrawable {
    return RippleDrawable(ColorStateList.valueOf(rippleColor), background, null)
}

fun View.setRoundedBackground(
    color: Int,
    radiusDp: Float,
    rippleColor: Int? = null,
    strokeColor: Int? = null,
    strokeWidthDp: Float = 0f,
) {
    val bg = roundedDrawable(context, color, radiusDp, strokeColor, strokeWidthDp)
    background = if (rippleColor != null) rippleDrawable(bg, rippleColor) else bg
}

/** Parakey's own lettering, in its two weights. */
fun Context.face(medium: Boolean = false): Typeface =
    runCatching { resources.getFont(if (medium) R.font.parakey_medium else R.font.parakey_text) }.getOrNull()
        ?: Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)

/** Rows on one card, with a hairline above each one that starts a new setting. */
class RowGroup(context: Context, private val line: Int) : LinearLayout(context) {
    private val paint = android.graphics.Paint()

    init { orientation = VERTICAL }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        paint.color = line
        var first = true
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility != VISIBLE) continue
            if (!first && child.tag != JOINED) canvas.drawRect(child.left.toFloat(), child.top.toFloat(), child.right.toFloat(), child.top + 1f, paint)
            first = false
        }
    }

    companion object { /** Marks a row that belongs to the one above it. */ const val JOINED = "joined" }
}

/** Give under the finger, and come back with a light spring. */
fun View.pressable() {
    val down = android.animation.ObjectAnimator.ofPropertyValuesHolder(this,
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, .97f),
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, .97f)).setDuration(90)
    val up = android.animation.ObjectAnimator.ofPropertyValuesHolder(this,
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f),
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f)).setDuration(240)
    up.interpolator = android.view.animation.OvershootInterpolator(1.6f)
    stateListAnimator = android.animation.StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), down)
        addState(intArrayOf(), up)
    }
}

private fun Context.circle(color: Int, sizeDp: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    setSize(dp(sizeDp), dp(sizeDp))
}

/** A plain pill and a round knob, at one size everywhere. */
fun Switch.refine(accent: Int, onAccent: Int, off: Int) {
    // The gap at each end belongs to the track: a Switch lets padding on the knob hang outside it.
    fun track(color: Int) = LayerDrawable(arrayOf(GradientDrawable().apply {
        cornerRadius = context.dp(15).toFloat()
        setColor(color)
        setSize(context.dp(50), context.dp(30))
    })).apply { setPadding(context.dp(4), 0, context.dp(4), 0) }
    trackDrawable = StateListDrawable().apply {
        setEnterFadeDuration(120)
        setExitFadeDuration(160)
        addState(intArrayOf(android.R.attr.state_checked), track(accent))
        addState(intArrayOf(), track(colorWithAlpha(off, 74)))
    }
    fun knob(color: Int) = InsetDrawable(context.circle(color, 22), 0, context.dp(4), 0, context.dp(4))
    thumbDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_checked), knob(onAccent))
        addState(intArrayOf(), knob(Color.WHITE))
    }
    thumbTintList = null
    trackTintList = null
    showText = false
    switchMinWidth = context.dp(50)
    background = null
}

fun SeekBar.refine(accent: Int, rest: Int) {
    fun bar(color: Int) = GradientDrawable().apply {
        cornerRadius = context.dp(2).toFloat()
        setColor(color)
    }
    progressDrawable = LayerDrawable(arrayOf(bar(colorWithAlpha(rest, 60)),
        ClipDrawable(bar(accent), Gravity.START, ClipDrawable.HORIZONTAL))).apply {
        setId(0, android.R.id.background)
        setId(1, android.R.id.progress)
        for (i in 0..1) {
            setLayerHeight(i, context.dp(4))
            setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
        }
    }
    thumb = context.circle(accent, 22)
    thumbOffset = context.dp(11)
    setPadding(context.dp(11), 0, context.dp(11), 0)
    splitTrack = false
}
