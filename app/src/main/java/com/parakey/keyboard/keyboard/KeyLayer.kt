package com.parakey.keyboard.keyboard

import android.annotation.TargetApi
import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build

/** The resting keys, kept as one picture on the graphics card. A key press only draws over it. */
@TargetApi(Build.VERSION_CODES.Q)
internal class KeyLayer {
    private val node = RenderNode("parakey-keys").apply { setUseCompositingLayer(true, null) }

    fun forget() = node.discardDisplayList()

    inline fun draw(canvas: Canvas, width: Int, height: Int, record: (Canvas) -> Unit) {
        if (!hasPicture(width, height)) {
            record(begin(width, height))
            end()
        }
        show(canvas)
    }

    fun hasPicture(width: Int, height: Int) = node.hasDisplayList() && node.width == width && node.height == height
    fun begin(width: Int, height: Int): Canvas {
        node.setPosition(0, 0, width, height)
        return node.beginRecording()
    }
    fun end() = node.endRecording()
    fun show(canvas: Canvas) = canvas.drawRenderNode(node)
}
