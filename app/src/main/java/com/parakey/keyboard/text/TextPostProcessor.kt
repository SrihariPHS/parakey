package com.parakey.keyboard.text

object TextPostProcessor {

    private val whitespace = Regex("\\s+")
    private val spaceBeforePunctuation = Regex("\\s+([,.;:!?])")

    private val commands = mapOf(
        "comma" to ",", "period" to ".", "question mark" to "?", "exclamation point" to "!",
        "new line" to "\n", "new paragraph" to "\n\n",
    )
    private val command = Regex("""\b(${commands.keys.joinToString("|")})\b[.,!?]?""", RegexOption.IGNORE_CASE)

    fun clean(raw: String, spokenPunctuation: Boolean = false): String {
        var text = raw.replace(whitespace, " ").trim()
        if (text.isEmpty()) return ""
        text = spaceBeforePunctuation.replace(text, "$1")
        if (spokenPunctuation) {
            text = command.replace(text) { commands.getValue(it.groupValues[1].lowercase()) }
                .replace(Regex(" +([,.!?])"), "$1")
                .replace(Regex("""[,]+([,!?])"""), "$1")
                .replace(Regex("""[.]+([!?])"""), "$1")
                .replace(Regex(" *\\n *"), "\n")
        }
        val first = text.firstOrNull() ?: return ""
        if (first.isLowerCase()) {
            text = first.uppercaseChar() + text.substring(1)
        }
        return text
    }

    private val fillers = Regex("""(?i)\b(?:u+h+|u+m+|e+rm+|a+h+m+)\b[, ]*""")
    private val question = Regex("""(?i)^(?:(?:what|how|when|why|where|who|which)\b|(?:are|is|do|did|can|will|could|would|have|should) (?:you|i|we|they|she|he|it|there)\b)""")
    private val technical = mapOf(
        "open code" to "OpenCode", "git hub" to "GitHub", "java script" to "JavaScript", "type script" to "TypeScript",
        "open ai" to "OpenAI", "chat gpt" to "ChatGPT", "android studio" to "Android Studio",
        "wi fi" to "Wi-Fi", "para key" to "Parakey", "kotlin" to "Kotlin",
    )

    fun dictation(
        raw: String, spoken: Boolean, removeFillers: Boolean, format: Boolean,
        names: Set<String>, aliases: Map<String, String>, grammar: Boolean = false,
    ): String {
        var text = if (removeFillers) raw.replace(fillers, "").trimStart(',', ' ') else raw
        if (text.none { it.isLetterOrDigit() } && removeFillers) return ""
        if (removeFillers) {
            text = text.replace(Regex("""(?i)^(hey|hi|hello)[, ]+actually[, ]+(?=(?:can|could|will|would) you\b)"""), "$1 ")
            text = text.replace(Regex("""(?i)\b([\p{L}']+(?: +[\p{L}']+){1,3})[ ,]+\1\b"""), "$1")
                .replace(Regex("""(?i)\b(i|the|we|can|could|please|to)[ ,]+\1\b"""), "$1")
        }
        text = clean(text, spoken)
        val vocabulary = (if (format) technical else emptyMap()) +
            names.filter { word -> word.any { it.isUpperCase() } }.associateBy { it.lowercase() } + aliases
        if (vocabulary.isNotEmpty()) {
            val terms = vocabulary.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
            text = Regex("""(?<![\p{L}\p{N}])(?:$terms)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
                .replace(text) { vocabulary[it.value.lowercase()] ?: it.value }
        }
        if (grammar) {
            val verbs = mapOf("sent" to "send", "went" to "go", "took" to "take", "saw" to "see", "made" to "make")
            text = Regex("""(?i)\b((?:can|could|will|would|should|did) (?:you|we|they|i|he|she) )(sent|went|took|saw|made)\b""")
                .replace(text) { it.groupValues[1] + verbs.getValue(it.groupValues[2].lowercase()) }
        }
        if (!format || text.isBlank()) return text
        text = text.replace(Regex("""(?i)^(hey|hi|hello) +(?=(?:can|could|will|would) you\b)"""), "$1, ")
        return text.split('\n').joinToString("\n") { line ->
            if (line.isBlank()) return@joinToString ""
            val sentences = line.trim().split(Regex("""(?<=[.!?]) +""")).map { sentence ->
                val cased = if (sentence.takeWhile { !it.isWhitespace() }.any { it.isUpperCase() }) sentence
                    else sentence.replaceFirstChar { it.uppercaseChar() }
                when {
                    cased.last() in ".?!:;,…\"”" -> cased
                    question.containsMatchIn(cased.replaceFirst(Regex("""(?i)^(?:hey|hi|hello), +"""), "")) -> "$cased?"
                    else -> "$cased."
                }
            }
            sentences.chunked(4).joinToString("\n\n") { it.joinToString(" ") }
        }
    }

    fun prependSpaceIfNeeded(before: CharSequence?, dictated: String): String {
        if (dictated.isEmpty()) return dictated
        if (before.isNullOrEmpty()) return dictated
        val last = before.last()
        val first = dictated.first()
        val needsSpace = (last.isLetterOrDigit() || last == ',' || last == '.' || last == '!' || last == '?' || last == ';' || last == ':') &&
            (first.isLetterOrDigit() || first == '"' || first == '\'')
        return if (needsSpace) " $dictated" else dictated
    }

    fun wordCount(text: String): Int =
        text.split(whitespace).count { it.isNotBlank() }
}
