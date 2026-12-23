package com.parakey.keyboard.keyboard

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.roundToInt

/** Keep the IME window anchored. Only the floating panel accepts input. */
internal class KeyboardHost(context: android.content.Context) : FrameLayout(context) {
    val keys = KeyboardView(context)
    private val dp = resources.displayMetrics.density
    private val grip = View(context)
    private val panel = FrameLayout(context)
    private var startX = 0f
    private var startY = 0f
    private var fractionX = .5f
    private var fractionY = .8f
    var floating = false
        private set

    init {
        addView(panel)
        panel.addView(keys, LayoutParams(-1, -2))
        panel.addView(grip, LayoutParams(-1, (24*dp).toInt()))
        grip.visibility = GONE
        grip.contentDescription = "Drag to move keyboard or tap to centre"
        var moved = false
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        grip.setOnClickListener {
            fractionX = .5f
            fractionY = .5f
            requestLayout()
        }
        grip.setOnTouchListener { handle, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    moved = false
                    startX = event.rawX - panel.x
                    startY = event.rawY - panel.y
                }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(event.rawX - startX - panel.x) > slop ||
                        kotlin.math.abs(event.rawY - startY - panel.y) > slop) moved = true
                    if (!moved) return@setOnTouchListener true
                    fractionX = ((event.rawX - startX - insetLeft) / maxOf(1, width-insetLeft-insetRight-panel.width)).coerceIn(0f, 1f)
                    fractionY = ((event.rawY - startY) / maxOf(1, height-panel.height)).coerceIn(0f, 1f)
                    requestLayout()
                }
                MotionEvent.ACTION_UP -> if (!moved) handle.performClick()
            }
            true
        }
    }

    private var insetLeft = 0
    private var insetRight = 0

    /** Keep the keys clear of a camera cutout while the keyboard's colour runs behind it. */
    fun setSideInsets(left: Int, right: Int) {
        if (insetLeft == left && insetRight == right) return
        insetLeft = left
        insetRight = right
        requestLayout()
    }

    private var look: Triple<Boolean, Int, Int>? = null

    fun configure(enabled: Boolean, color: Int, hint: Int) {
        val next = Triple(enabled, color, hint)
        if (look == next) return
        look = next
        floating = enabled
        grip.visibility = if (floating) VISIBLE else GONE
        val keysLayout = keys.layoutParams as LayoutParams
        keysLayout.topMargin = if (floating) (24*dp).toInt() else 0
        keys.layoutParams = keysLayout
        if (floating) background = null else setBackgroundColor(color)
        panel.background = if (floating) GradientDrawable().apply {
            cornerRadius = 20*dp
            setColor(color)
        } else null
        grip.background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            cornerRadius = 3*dp
            setColor(hint)
        }, .42f, .41f, .42f, .41f)
        panel.clipToOutline = floating
        panel.elevation = if (floating) 5*dp else 0f
        requestLayout()
    }

    override fun onMeasure(w: Int, h: Int) {
        val whole = MeasureSpec.getSize(w)
        val full = whole - insetLeft - insetRight
        val target = if (floating) minOf(full, (354*dp).roundToInt(), maxOf((284*dp).toInt(), full*82/100)) else full
        panel.measure(MeasureSpec.makeMeasureSpec(target, MeasureSpec.EXACTLY), getChildMeasureSpec(h, 0, -2))
        val desired = if (floating) maxOf(panel.measuredHeight, resources.displayMetrics.heightPixels*78/100) else panel.measuredHeight
        setMeasuredDimension(whole, resolveSize(desired, h))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val x = insetLeft + if (floating) ((width-insetLeft-insetRight-panel.measuredWidth)*fractionX).roundToInt() else 0
        val y = if (floating) ((height-panel.measuredHeight)*fractionY).roundToInt() else height-panel.measuredHeight
        panel.layout(x,y,x+panel.measuredWidth,y+panel.measuredHeight)
    }

    fun windowBounds(): Rect {
        val location = IntArray(2)
        panel.getLocationInWindow(location)
        return Rect(location[0], location[1], location[0]+panel.width, location[1]+panel.height)
    }
}
