package com.parakey.keyboard.text

import kotlin.math.ln

/** A bounded beam of plausible spellings for just the word under the cursor. */
internal class TouchWord {
    private data class Choice(val text: String, val cost: Float)
    private var original = ""
    private var beam = listOf(Choice("", 0f))

    fun clear() {
        if (original.isEmpty()) return
        original = ""
        beam = listOf(Choice("", 0f))
    }

    fun push(letter: Char, alternatives: List<Pair<Char, Float>>) {
        if (original.length >= 24) clear()
        original += letter
        val next = ArrayList<Choice>()
        for (prefix in beam) {
            next.add(Choice(prefix.text + letter, prefix.cost))
            for ((other, penalty) in alternatives) {
                next.add(Choice(prefix.text + other, prefix.cost + penalty))
            }
        }
        beam = next.sortedBy { it.cost }.take(16)
    }

    fun suggest(prefix: String, expected: List<String>, personal: Set<String>): String? {
        if (prefix.length < 3 || !original.equals(prefix, true) || prefix.drop(1).any { it.isUpperCase() }) return null
        val best = beam.asSequence().filter { it.text != original && SuggestionEngine.isKnown(it.text, personal) }
            .minByOrNull {
                val rank = if (it.text in personal) 1 else SuggestionEngine.frequencyRank(it.text)
                it.cost + .055f * ln(1f + rank) - if (it.text in expected) .45f else 0f
            } ?: return null
        if (best.cost > .8f) return null
        return if (prefix.first().isUpperCase()) best.text.replaceFirstChar { it.uppercaseChar() } else best.text
    }
}
