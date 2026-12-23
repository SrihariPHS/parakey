package com.parakey.keyboard.keyboard

import android.content.Context
import com.parakey.keyboard.SettingsStore
import kotlin.math.roundToInt

/** Persist only a bounded vector of normalised key-centre offsets per layout and posture. */
internal class TouchProfile(context: Context) {
    private val storage = context.getSharedPreferences("key_centres", Context.MODE_PRIVATE)
    private var profile = ""
    private var base = ""
    private var twoThumbBudget = 0
    private var dirty = 0
    private var persistent = false
    val x = FloatArray(26)
    val y = FloatArray(26)

    fun configure(settings: SettingsStore, landscape: Boolean) {
        val side = if (settings.widthPercent == 100) 0 else settings.alignment
        val geometry = if (settings.layoutMode == 0 && settings.spacing == 5) "" else "-${settings.layoutMode}-${settings.spacing}"
        val next = "${if (landscape) "wide" else "tall"}-${settings.widthPercent}-${settings.heightPercent}-${settings.compactKeys}-$side$geometry"
        if (next == base && persistent == settings.rememberTouch) return
        flush()
        persistent = settings.rememberTouch
        base = next
        twoThumbBudget = 0
        select(base)
    }

    private fun select(name: String) {
        flush()
        profile = name
        x.fill(0f)
        y.fill(0f)
        if (!persistent) return
        val saved = storage.getString(name, null) ?: return
        if (saved.length != 52) return
        for (i in x.indices) {
            x[i] = (saved[i].code - 64).coerceIn(-18,18) / 100f
            y[i] = (saved[i+26].code - 64).coerceIn(-18,18) / 100f
        }
    }

    fun overlap() {
        if (twoThumbBudget == 0) select("$base-pair")
        twoThumbBudget = 30
    }

    fun updated() {
        if (++dirty >= 12) flush()
        if (twoThumbBudget > 0 && --twoThumbBudget == 0) select(base)
    }

    fun flush() {
        if (dirty > 0 && persistent && profile.isNotEmpty()) {
            val data = (x + y).map { (64 + (it*100).roundToInt()).toChar() }.joinToString("")
            storage.edit().putString(profile, data).apply()
        }
        dirty = 0
    }

    fun reset() {
        dirty = 0
        storage.edit().clear().apply()
        twoThumbBudget = 0
        select(base)
    }
}
