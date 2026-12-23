package com.parakey.keyboard.keyboard

import android.content.Context
import android.media.AudioManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Asking for the volume waits on the system, so the click is played away from the thread that draws. */
internal object KeySound {
    val played = AtomicInteger()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "parakey-sound").apply { isDaemon = true } }

    fun play(context: Context) {
        val app = context.applicationContext ?: context
        worker.execute {
            try {
                val manager = app.getSystemService(AudioManager::class.java) ?: return@execute
                if (manager.getStreamVolume(AudioManager.STREAM_SYSTEM) <= 0) return@execute
                manager.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.65f)
                played.incrementAndGet()
            } catch (_: Throwable) {
                // Sound effects are best-effort; a silent device must never crash typing.
            }
        }
    }
}
