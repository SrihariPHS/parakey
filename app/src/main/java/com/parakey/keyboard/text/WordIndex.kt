package com.parakey.keyboard.text

/** Symmetric deletes. Verify every hash hit with the actual edit distance before use. */
internal class WordIndex(private val words: List<String>) {
    private val buckets = HashMap<Int, MutableList<Int>>()
    init {
        words.forEachIndexed { i, word ->
            keys(word) { buckets.getOrPut(it) { ArrayList() }.add(i) }
        }
    }

    private inline fun keys(word: String, accept: (Int) -> Unit) {
        accept(word.hashCode())
        var suffix = 0
        var power = 1
        var prefix = word.hashCode()
        // Hash each single deletion without allocating substrings.
        for (i in word.lastIndex downTo 0) {
            prefix = (prefix - word[i].code) * -1108378657 // inverse of 31 modulo 2^32
            accept(prefix * power + suffix)
            suffix += power * word[i].code
            power *= 31
        }
    }

    fun candidates(word: String): List<String> {
        val found = sortedSetOf<Int>()
        keys(word) { buckets[it]?.let(found::addAll) }
        return found.map(words::get)
    }
}
