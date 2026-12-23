package com.parakey.bench

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A plain text field in its own process. It times whichever keyboard is selected from the outside. */
class BenchActivity : Activity() {
    lateinit var field: EditText
    @Volatile var changedAt = 0L
    @Volatile var latch: CountDownLatch? = null
    @Volatile var shownAt = 0L
    @Volatile var shown: CountDownLatch? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = android.view.Gravity.TOP
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    changedAt = System.nanoTime()
                    latch?.countDown()
                }
            })
        }
        setContentView(FrameLayout(this).apply { setPadding(40, 200, 40, 0); addView(field) })
        field.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_STOP) {
            override fun onProgress(i: WindowInsets, a: MutableList<WindowInsetsAnimation>) = i
            override fun onStart(a: WindowInsetsAnimation, b: WindowInsetsAnimation.Bounds): WindowInsetsAnimation.Bounds {
                // The slide only begins once the keyboard has drawn its first frame.
                if (field.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
                    shownAt = System.nanoTime()
                    shown?.countDown()
                }
                return b
            }
        })
    }
}

class Bench : Instrumentation() {
    private lateinit var args: Bundle
    override fun onCreate(arguments: Bundle) { args = arguments; start() }

    private fun send(action: Int, x: Float, y: Float, down: Long, at: Long = SystemClock.uptimeMillis()) {
        val e = MotionEvent.obtain(down, at, action, x, y, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        uiAutomation.injectInputEvent(e, false)
        e.recycle()
    }

    private fun stats(name: String, values: List<Double>, out: Bundle) {
        val v = values.sorted()
        fun at(p: Double) = v[((v.size - 1) * p).toInt()]
        out.putString(name, "n=%d median=%.2f p90=%.2f p95=%.2f max=%.2f mean=%.2f".format(
            v.size, at(.5), at(.9), at(.95), v.last(), v.average()))
    }

    override fun onStart() {
        val out = Bundle()
        // keys: "a:12:34;b:56:78" in screen pixels
        val keys = args.getString("keys").orEmpty().split(';').filter { it.isNotEmpty() }.associate {
            val (k, x, y) = it.split(',')
            k to (x.toFloat() to y.toFloat())
        }
        val activity = startActivitySync(Intent(targetContext, BenchActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as BenchActivity
        val imm = activity.getSystemService(InputMethodManager::class.java)
        waitForIdleSync()
        try {
            fun show(): Double {
                val l = CountDownLatch(1)
                activity.shown = l
                var from = 0L
                runOnMainSync { activity.field.requestFocus(); from = System.nanoTime(); imm.showSoftInput(activity.field, 0) }
                if (!l.await(8, TimeUnit.SECONDS)) return -1.0
                return (activity.shownAt - from) / 1e6
            }
            when (args.getString("mode")) {
                "open" -> {
                    val times = ArrayList<Double>()
                    repeat(args.getString("n", "15").toInt()) {
                        val t = show()
                        if (t > 0) times.add(t)
                        SystemClock.sleep(500)
                        runOnMainSync { imm.hideSoftInputFromWindow(activity.field.windowToken, 0) }
                        SystemClock.sleep(500)
                    }
                    out.putString("raw", times.joinToString(",") { "%.1f".format(it) })
                    stats("open_ms", times, out)
                }
                "type" -> {
                    show()
                    SystemClock.sleep(1200)
                    val gap = args.getString("gap", "110").toLong()
                    val letters = ArrayList<Double>()
                    val spaces = ArrayList<Double>()
                    var missed = 0
                    val text = args.getString("text", "we can meet at the station tomorrow morning and talk about the project with everyone").replace('_', ' ')
                    repeat(args.getString("n", "2").toInt()) {
                        for (c in "$text ") {
                            val (x, y) = keys[if (c == ' ') "space" else c.toString()] ?: continue
                            val started = SystemClock.uptimeMillis()
                            send(MotionEvent.ACTION_DOWN, x, y, started)
                            SystemClock.sleep(28)
                            val l = CountDownLatch(1)
                            activity.latch = l
                            val from = System.nanoTime()
                            send(MotionEvent.ACTION_UP, x, y, started)
                            if (l.await(1500, TimeUnit.MILLISECONDS)) {
                                (if (c == ' ') spaces else letters).add((activity.changedAt - from) / 1e6)
                            } else missed++
                            val left = gap - (SystemClock.uptimeMillis() - started)
                            if (left > 0) SystemClock.sleep(left)
                        }
                    }
                    stats("letter_ms", letters, out)
                    stats("space_ms", spaces, out)
                    out.putString("missed", "$missed")
                    out.putString("text", activity.field.text.toString().takeLast(90))
                }
                "swipe" -> {
                    show()
                    SystemClock.sleep(1200)
                    val times = ArrayList<Double>()
                    val words = args.getString("text", "").split('_')
                    val got = ArrayList<String>()
                    repeat(args.getString("n", "3").toInt()) {
                        for (word in words) {
                            val pts = word.map { keys.getValue(it.toString()) }
                            val started = SystemClock.uptimeMillis()
                            send(MotionEvent.ACTION_DOWN, pts[0].first, pts[0].second, started)
                            for (i in 1 until pts.size) for (s in 1..6) {
                                SystemClock.sleep(9)
                                val f = s / 6f
                                send(MotionEvent.ACTION_MOVE, pts[i-1].first + (pts[i].first-pts[i-1].first)*f,
                                    pts[i-1].second + (pts[i].second-pts[i-1].second)*f, started)
                            }
                            SystemClock.sleep(20)
                            val l = CountDownLatch(1)
                            activity.latch = l
                            val from = System.nanoTime()
                            send(MotionEvent.ACTION_UP, pts.last().first, pts.last().second, started)
                            if (l.await(1500, TimeUnit.MILLISECONDS)) times.add((activity.changedAt - from) / 1e6)
                            SystemClock.sleep(320)
                            got.add(activity.field.text.toString().trim().substringAfterLast(' '))
                        }
                    }
                    stats("swipe_ms", times, out)
                    out.putString("right", got.withIndex().count { it.value.equals(words[it.index % words.size], true) }.toString() + "/" + got.size)
                }
            }
        } catch (t: Throwable) {
            out.putString("error", t.stackTraceToString().take(600))
        }
        finish(Activity.RESULT_OK, out)
    }
}
