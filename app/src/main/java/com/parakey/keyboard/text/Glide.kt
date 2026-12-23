package com.parakey.keyboard.text

import kotlin.math.hypot
import kotlin.math.ln

/** Letter centres and touch samples are in the same coordinate system (key widths). */
object Glide {
    data class Point(val x: Float, val y: Float) {
        fun distance(other: Point) = hypot(x - other.x, y - other.y)
    }

    // Compare the shapes at equal distances so a pause doesn't count as a repeated letter.
    private fun sample(path: List<Point>): List<Point> {
        val lengths = FloatArray(path.size)
        for (i in 1..path.lastIndex) lengths[i] = lengths[i-1] + path[i].distance(path[i-1])
        var end = 1
        return List(20) { i ->
            val target = lengths.last() * i / 19
            while (end < path.lastIndex && lengths[end] < target) end++
            val start = path[end-1]
            val fraction = (target - lengths[end-1]) / (lengths[end] - lengths[end-1]).coerceAtLeast(.001f)
            Point(start.x + (path[end].x-start.x)*fraction, start.y + (path[end].y-start.y)*fraction)
        }
    }

    private data class Shape(val length: Float, val points: List<Point>)
    private val shapes = android.util.LruCache<String, Shape>(1536)
    private var layout = emptyMap<Char, Point>()

    fun match(trace: List<Point>, centres: Map<Char, Point>, words: List<String>) =
        ranked(trace, centres, words).firstOrNull()

    @Synchronized fun ranked(
        trace: List<Point>, centres: Map<Char, Point>, words: List<String>,
        predictions: List<String> = emptyList(), personal: List<String> = emptyList(),
    ): List<String> {
        if (trace.size < 3) return emptyList()
        if (centres != layout) {
            shapes.evictAll()
            layout = centres.toMap()
        }
        val input = sample(trace)
        val best = ArrayList<String>(4)
        val scores = ArrayList<Float>(4)
        // Gaussian path likelihood with a frequency prior. Prune on path length
        // before resampling templates to keep ambiguous endpoints inexpensive.
        val length = trace.zipWithNext { a, b -> a.distance(b).toDouble() }.sum().toFloat()
        for (word in words) {
            if (word.length !in 3..16) continue
            val templateData = shapes.get(word) ?: run {
                val shape = word.mapNotNull { centres[it] }
                if (shape.size != word.length) null else {
                    var expected = 0f
                    for (i in 1..shape.lastIndex) expected += shape[i-1].distance(shape[i])
                    Shape(expected, sample(shape)).also { if (word !in personal) shapes.put(word, it) }
                }
            } ?: continue
            if (kotlin.math.abs(templateData.length - length) > 2f + length * .42f) continue
            val template = templateData.points
            var squared = 0f
            for (i in input.indices) {
                val dx = input[i].x - template[i].x
                val dy = input[i].y - template[i].y
                squared += dx*dx + dy*dy
            }
            val mse = squared / input.size
            if (mse > .65f) continue
            val rank = if (word in personal) 1 else SuggestionEngine.frequencyRank(word)
            val cost = mse / .50f + .043f * ln(1f + rank) +
                .12f * (template.first().distance(input.first()) + template.last().distance(input.last())) -
                (if (word in predictions) .24f else 0f)
            if (cost >= 1.55f || word in best) continue
            val pos = scores.indexOfFirst { it > cost }.let { if (it < 0) scores.size else it }
            if (pos >= 3) continue
            best.add(pos, word)
            scores.add(pos, cost)
            if (best.size > 3) {
                best.removeAt(3)
                scores.removeAt(3)
            }
        }
        return best
    }
}
