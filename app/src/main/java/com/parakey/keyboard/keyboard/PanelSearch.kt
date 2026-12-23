package com.parakey.keyboard.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils

/** Local modal input. Search terms never reach an editor, dictionary or tap profile. */
internal class PanelSearch(val clips: Boolean) {
    var query = ""
    var down: String? = null
    private var results = emptyList<String>()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    fun update(history: List<String>) {
        down = null
        results = if (clips) history.filter { it.contains(query, true) }.take(3)
        else tags.filterValues { it.contains(query, true) }.keys.take(3)
    }

    fun result(index: Int) = results.getOrNull(index)

    fun draw(canvas: Canvas, palette: KeyboardPalette, width: Int, height: Float, density: Float,
        face: android.graphics.Typeface) {
        val cell = width / 5f
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = face
        for (i in 0..4) {
            val label = when (i) {
                0 -> query.ifEmpty { if (clips) "Clips" else "Emoji" }
                4 -> "Close"
                else -> result(i-1) ?: if (i == 2 && results.isEmpty()) "No match" else ""
            }
            paint.textSize = (if (i == 0 || i == 4 || clips || results.isEmpty()) 14f else 23f)*density
            paint.color = if (i == 0 || i == 4) palette.accent else palette.text
            val truncate = if (i == 0) TextUtils.TruncateAt.START else TextUtils.TruncateAt.END
            val text = TextUtils.ellipsize(label.replace('\n', ' '), paint, cell-6*density, truncate)
            canvas.drawText(text.toString(), cell*(i+.5f), (height-paint.ascent()-paint.descent())/2, paint)
        }
    }

    companion object {
        private val tags = mapOf(
            "😂" to "laugh tears funny joy", "❤️" to "red heart love", "👍" to "thumbs up yes ok",
            "😀" to "happy smile grin", "🤣" to "rolling laugh funny", "😅" to "sweat relief smile",
            "🥰" to "love hearts smile", "😍" to "heart eyes love", "😘" to "kiss love",
            "😭" to "cry sad tears", "🥲" to "smiling tear", "😢" to "sad crying",
            "🥺" to "please pleading", "😉" to "wink", "😎" to "cool sunglasses",
            "😴" to "sleep tired", "🤔" to "think question", "😡" to "angry mad",
            "🤯" to "mind blown", "🫠" to "melt", "😬" to "grimace", "🙄" to "eye roll",
            "💀" to "skull dead", "🔥" to "fire hot", "💯" to "hundred 100", "👀" to "eyes look",
            "👋" to "hello wave bye", "🙏" to "thanks pray please", "🙌" to "hands celebrate",
            "🫶" to "heart hands", "👎" to "thumbs down no", "👌" to "ok hand", "👏" to "clap",
            "💪" to "strong arm muscle", "🎉" to "party celebrate", "🎂" to "cake birthday",
            "🎁" to "gift birthday", "✨" to "sparkles stars", "🚀" to "rocket launch space",
            "🌙" to "moon night", "☀️" to "sun day", "🌈" to "rainbow", "🌧️" to "rain cloud",
            "☕" to "coffee tea", "🍕" to "pizza food", "🍔" to "burger food", "🍻" to "beer cheers",
            "🐶" to "dog puppy", "🐱" to "cat kitten", "🌹" to "rose flower", "🚗" to "car",
            "✈️" to "plane travel", "🏠" to "home house", "💻" to "computer laptop code",
            "📸" to "camera photo", "🎵" to "music note", "⚽" to "football soccer",
            "✅" to "yes check done tick", "❌" to "no cross", "⚠️" to "warning",
        )
    }
}
