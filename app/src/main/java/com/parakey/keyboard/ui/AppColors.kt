package com.parakey.keyboard.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import com.parakey.keyboard.SettingsStore
import com.parakey.keyboard.keyboard.KeyboardTheme

/** The colours of Parakey's own screens, cut from the same cloth as the keyboard. */
data class AppColors(
    val background: Int,
    val card: Int,
    val text: Int,
    val muted: Int,
    val border: Int,
    val accent: Int,
    val onAccent: Int,
    val danger: Int,
    val warning: Int,
) {
    companion object {
        fun isNight(context: Context, settings: SettingsStore) = when (settings.theme) {
            "dark", "amoled" -> true
            "light" -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }

        fun of(settings: SettingsStore, night: Boolean): AppColors {
            val accent = KeyboardTheme.accentPalette(settings.accent, night)
            val black = night && settings.theme == "amoled"
            return if (night) AppColors(
                background = if (black) Color.BLACK else Color.rgb(16, 18, 20),
                card = if (black) Color.rgb(16, 17, 19) else Color.rgb(28, 31, 34),
                text = Color.rgb(241, 244, 246),
                muted = Color.rgb(154, 165, 173),
                border = if (black) Color.rgb(38, 41, 44) else Color.rgb(46, 51, 56),
                accent = accent.color,
                onAccent = accent.onColor,
                danger = Color.rgb(251, 113, 133),
                warning = Color.rgb(251, 191, 36),
            ) else AppColors(
                background = Color.rgb(240, 243, 245),
                card = Color.WHITE,
                text = Color.rgb(18, 24, 28),
                muted = Color.rgb(84, 96, 105),
                border = Color.rgb(226, 231, 235),
                accent = accent.color,
                onAccent = accent.onColor,
                danger = Color.rgb(190, 18, 60),
                warning = Color.rgb(146, 64, 14),
            )
        }
    }
}
