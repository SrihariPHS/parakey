package com.parakey.keyboard

import com.parakey.keyboard.text.SuggestionEngine
import org.junit.Assert.assertEquals
import org.junit.Test

/** The scans that run on every key replaced these patterns. They have to agree with them. */
class TextScanTest {
    private val word = Regex("""[\p{L}']+\z""")
    private val lead = Regex("""[a-z']+(?: +[a-z']+){0,3}\z""")

    private fun oldWord(text: String) = word.find(text)?.value.orEmpty()
    private fun oldContext(text: String) = lead.find(text.dropLast(oldWord(text).length).trimEnd(' ').lowercase())
        ?.value?.replace(Regex(" +"), " ").orEmpty()

    @Test fun agreesWithThePatternsItReplaced() {
        val pieces = listOf("a", "the", "don't", "'", " ", "  ", "é", "ß", "Ñandu", "7", ".", ", ", "\n", "you", "I'll", "😀", "@", "-", "Привет", "𝒜")
        val random = java.util.Random(7)
        repeat(20_000) {
            val text = buildString { repeat(random.nextInt(9)) { append(pieces[random.nextInt(pieces.size)]) } }
            assertEquals("word in «$text»", oldWord(text), SuggestionEngine.currentWord(text))
            assertEquals("context in «$text»", oldContext(text), SuggestionEngine.context(text))
        }
    }

    @Test fun aNewLineEndsTheWordAndItsContext() {
        assertEquals("", SuggestionEngine.currentWord("hello\n"))
        assertEquals("", SuggestionEngine.context("see you\n"))
    }
}
