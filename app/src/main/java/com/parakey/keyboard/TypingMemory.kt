package com.parakey.keyboard

import android.content.Context

/** Bounded local counts. Only opt-in learning persists beyond this service lifetime. */
class TypingMemory(context: Context) {
    private val prefs = context.getSharedPreferences("typing_counts", Context.MODE_PRIVATE)
    private val settings = SettingsStore(context)
    private val session = linkedMapOf<String, Int>()
    private val token = Regex("[a-z]+(?:'[a-z]+)?")
    private var snapshot: String? = null
    private var protectedCache: Set<String>? = null
    private val counts = linkedMapOf<String, Int>()

    private fun load() {
        val data = prefs.getString("counts", "").orEmpty()
        if (snapshot == data) return
        counts.clear()
        for (entry in data.split('|')) {
            val n = entry.substringAfterLast(':').toIntOrNull() ?: continue
            counts[entry.substringBeforeLast(':')] = n.coerceIn(1, 99)
        }
        snapshot = data
        protectedCache = null
    }

    private fun save() {
        while (counts.size > 512) counts.remove(counts.keys.first())
        protectedCache = null
        snapshot = counts.entries.joinToString("|") { "${it.key}:${it.value}" }
        prefs.edit().putString("counts", snapshot).apply()
    }

    fun clear() {
        session.clear()
        counts.clear()
        save()
    }

    private fun increment(key: String) {
        counts[key] = ((counts.remove(key) ?: 0) + 1).coerceAtMost(99)
    }

    fun reject(original: String) {
        val word = original.lowercase()
        if (word.length !in 1..24 || !token.matches(word)) return
        val key = "!$word"
        if (settings.learnPhrases) {
            load()
            increment(key)
            save()
        } else {
            session[key] = (session.remove(key) ?: 0) + 1
            if (session.size > 64) session.remove(session.keys.first())
        }
    }

    fun record(context: String, original: String) {
        if (!settings.learnPhrases) return
        val word = original.lowercase()
        if (word.length !in 2..24 || !token.matches(word)) return
        load()
        increment(word)
        val previous = context.split(' ').takeLast(2)
        if (previous.all { it.length in 1..24 && token.matches(it) }) {
            increment(previous.last() + " " + word)
            if (previous.size == 2) increment(previous.joinToString(" ") + " " + word)
        }
        save()
    }

    fun protectedWords(): Set<String> {
        if (!settings.learnPhrases) return if (session.isEmpty()) emptySet() else protectedIn(session)
        load()
        return protectedCache ?: protectedIn(counts).also { protectedCache = it }
    }

    private fun protectedIn(active: Map<String, Int>) =
        active.filter { (key, n) -> n >= 2 && ' ' !in key }.keys.mapTo(mutableSetOf()) { it.removePrefix("!") }

    fun following(context: String): List<String> {
        if (!settings.learnPhrases || context.isEmpty()) return emptyList()
        load()
        val pair = context.split(' ').takeLast(2).joinToString(" ")
        fun after(key: String) = counts.entries.filter {
            it.value >= 2 && it.key.substringBeforeLast(' ', "") == key
        }.sortedByDescending { it.value }.map { it.key.substringAfterLast(' ') }
        return (after(pair) + after(pair.substringAfterLast(' '))).distinct().take(5)
    }
}
