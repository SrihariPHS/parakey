package com.parakey.keyboard.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

data class KeyboardPalette(
    val background: Int,
    val key: Int,
    /** The number row: present, but quieter than the letters. */
    val digit: Int,
    /** Letters and accents held above the keys. */
    val raised: Int,
    val keyPressed: Int,
    val special: Int,
    val specialPressed: Int,
    val text: Int,
    val hint: Int,
    val accent: Int,
    val accentPressed: Int,
    val onAccent: Int,
    val suggestionBg: Int,
    val suggestionText: Int,
    val border: Int,
    /** The crisp lower edge of a key. */
    val shadow: Int,
    /** One of three soft steps under a raised surface. */
    val lift: Int,
    val danger: Int,
    val warning: Int,
    val overlay: Int,
)

data class KeyboardDimens(
    val topBar: Float = 52f,
    val row: Float = 52f,
    val gap: Float = 6f,
    /** Added between rows, on top of [gap]. */
    val rowGap: Float = 0f,
    val sidePad: Float = 4f,
    val keyRadius: Float = 9f,
    val letterSize: Float = 22f,
    val specialSize: Float = 12.5f,
    val emojiSize: Float = 24f,
    val micRadius: Float = 17f,
    val gearRadius: Float = 17f,
    val voiceMicRadius: Float = 46f,
    val topBarMicCenterFromRight: Float = 28f,
    val topBarGearCenterFromRight: Float = 70f,
    val suggestionHeight: Float = 36f,
)

data class AccentPalette(
    val color: Int,
    val pressed: Int,
    val onColor: Int,
)

object KeyboardTheme {

    val accents = listOf("mint", "blue", "violet", "sunset", "rose")

    fun isNight(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    fun accentPalette(name: String, dark: Boolean): AccentPalette = when (name.lowercase()) {
        "blue" -> if (dark) {
            AccentPalette(Color.rgb(96, 165, 250), Color.rgb(59, 130, 246), Color.rgb(8, 47, 73))
        } else {
            AccentPalette(Color.rgb(37, 99, 235), Color.rgb(29, 78, 216), Color.WHITE)
        }
        "violet" -> if (dark) {
            AccentPalette(Color.rgb(167, 139, 250), Color.rgb(139, 92, 246), Color.rgb(46, 16, 101))
        } else {
            AccentPalette(Color.rgb(124, 58, 237), Color.rgb(109, 40, 217), Color.WHITE)
        }
        "sunset" -> if (dark) {
            AccentPalette(Color.rgb(251, 146, 60), Color.rgb(249, 115, 22), Color.rgb(67, 20, 7))
        } else {
            AccentPalette(Color.rgb(194, 65, 12), Color.rgb(154, 52, 18), Color.WHITE)
        }
        "rose" -> if (dark) {
            AccentPalette(Color.rgb(251, 113, 133), Color.rgb(244, 63, 94), Color.rgb(76, 5, 25))
        } else {
            AccentPalette(Color.rgb(190, 18, 60), Color.rgb(159, 18, 57), Color.WHITE)
        }
        else -> if (dark) {
            AccentPalette(Color.rgb(84, 209, 168), Color.rgb(58, 178, 140), Color.rgb(3, 40, 30))
        } else {
            AccentPalette(Color.rgb(12, 124, 91), Color.rgb(9, 100, 74), Color.WHITE)
        }
    }

    fun palette(
        context: Context,
        mode: String? = null,
        accentName: String = "mint",
    ): KeyboardPalette {
        val amoled = mode == "amoled"
        val forceDark = when (mode) {
            "dark", "amoled" -> true
            "light" -> false
            else -> null
        }
        val dark = forceDark ?: isNight(context)
        val accent = accentPalette(accentName, dark)
        return when {
            amoled -> darkPalette(accent).copy(
                background = Color.BLACK,
                key = Color.rgb(25, 27, 29),
                digit = Color.rgb(15, 16, 18),
                raised = Color.rgb(47, 51, 55),
                keyPressed = Color.rgb(58, 63, 68),
                special = Color.rgb(13, 14, 15),
                specialPressed = Color.rgb(42, 46, 50),
                suggestionBg = Color.rgb(25, 27, 29),
                border = Color.rgb(40, 40, 40),
                shadow = Color.TRANSPARENT,
                overlay = Color.BLACK,
            )
            dark -> darkPalette(accent)
            else -> lightPalette(accent)
        }
    }

    private fun lightPalette(accent: AccentPalette) = KeyboardPalette(
        background = Color.rgb(228, 232, 235),
        key = Color.WHITE,
        digit = Color.rgb(241, 243, 245),
        raised = Color.WHITE,
        keyPressed = Color.rgb(198, 207, 214),
        special = Color.rgb(207, 214, 219),
        specialPressed = Color.rgb(180, 190, 198),
        text = Color.rgb(18, 24, 28),
        hint = Color.rgb(84, 96, 105),
        accent = accent.color,
        accentPressed = accent.pressed,
        onAccent = accent.onColor,
        suggestionBg = Color.WHITE,
        suggestionText = Color.rgb(58, 69, 77),
        border = Color.rgb(214, 220, 225),
        shadow = Color.argb(38, 20, 34, 44),
        lift = Color.argb(13, 20, 34, 44),
        danger = Color.rgb(225, 29, 72),
        warning = Color.rgb(217, 119, 6),
        overlay = Color.rgb(248, 250, 252),
    )

    private fun darkPalette(accent: AccentPalette) = KeyboardPalette(
        background = Color.rgb(20, 23, 25),
        key = Color.rgb(48, 53, 58),
        digit = Color.rgb(36, 40, 44),
        raised = Color.rgb(66, 73, 79),
        keyPressed = Color.rgb(82, 91, 99),
        special = Color.rgb(32, 36, 39),
        specialPressed = Color.rgb(66, 74, 81),
        text = Color.rgb(241, 244, 246),
        hint = Color.rgb(154, 165, 173),
        accent = accent.color,
        accentPressed = accent.pressed,
        onAccent = accent.onColor,
        suggestionBg = Color.rgb(48, 53, 58),
        suggestionText = Color.rgb(200, 208, 214),
        border = Color.rgb(52, 58, 63),
        shadow = Color.argb(110, 0, 0, 0),
        lift = Color.argb(34, 0, 0, 0),
        danger = Color.rgb(251, 113, 133),
        warning = Color.rgb(251, 191, 36),
        overlay = Color.rgb(20, 23, 25),
    )
}
