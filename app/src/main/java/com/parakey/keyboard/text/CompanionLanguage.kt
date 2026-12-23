package com.parakey.keyboard.text

import android.content.Context
import com.parakey.keyboard.R
import java.text.Normalizer

/** One compact, frequency-ordered text block per two-letter prefix. */
internal class CompanionLanguage(context: Context, val id: Int) {
    private val data: String
    private val offsets = HashMap<String, Int>()
    private val marks = Regex("""\p{M}+""")
    private fun fold(s: String) = Normalizer.normalize(s.lowercase().replace("ß", "ss"), Normalizer.Form.NFD).replace(marks, "")

    init {
        val raw = intArrayOf(0, R.raw.lang_es, R.raw.lang_fr, R.raw.lang_de, R.raw.lang_pt_br)[id]
        data = context.resources.openRawResource(raw).bufferedReader().use { it.readText() }
        var pos = 0
        var previous = ""
        while (pos < data.length) {
            if (!data.startsWith(previous, pos) || previous.isEmpty()) {
                previous = data.substring(pos, pos + 2)
                offsets[previous] = pos
            }
            pos = data.indexOf('\n', pos) + 1
        }
    }

    private fun lookup(word: String, exactOnly: Boolean): List<String> {
        if (word.length < 2) return emptyList()
        val key = fold(word)
        val prefix = key.take(2)
        var pos = offsets[prefix] ?: return emptyList()
        val result = ArrayList<String>(4)
        while (data.startsWith(prefix, pos)) {
            val end = data.indexOf('\n', pos)
            if (data.startsWith(key, pos)) {
                val exact = data[pos + key.length] == ' '
                if (exact || (!exactOnly && result.size < 3)) {
                    val spelling = data.substring(data.indexOf(' ', pos) + 1, end)
                    if (exact) {
                        result.add(0, spelling)
                        if (exactOnly) break
                    } else result.add(spelling)
                }
            }
            pos = end + 1
        }
        return result
    }

    fun candidates(word: String) = lookup(word, false)
    fun protects(word: String) = lookup(word, true).isNotEmpty()
}
