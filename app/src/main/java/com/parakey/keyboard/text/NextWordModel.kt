package com.parakey.keyboard.text

import java.io.DataInputStream
import kotlin.math.tanh

/** Frozen four-token feed-forward model. */
internal class NextWordModel(input: DataInputStream) {
    private class Tensor(input: DataInputStream, size: Int) {
        val scale = input.readFloat().also { require(it.isFinite() && it > 0) }
        val bytes = ByteArray(size).also { input.readFully(it) }
        operator fun get(i: Int) = bytes[i] * scale
    }

    init { require(input.readInt() == 0x504b3032) }
    private val words = List(3072) {
        buildString {
            while (true) {
                val c = input.readUnsignedByte()
                if (c == 10) break
                require(c in 32..126 && length < 64)
                append(c.toChar())
            }
        }
    }
    private val ids = words.withIndex().associate { it.value to it.index }
    private val embeddings = Tensor(input, words.size * 32)
    private val projection = Tensor(input, 64 * 128)
    private val hiddenBias = Tensor(input, 64)
    private val output = Tensor(input, words.size * 64)
    private val outputBias = Tensor(input, words.size)
    fun predict(context: String): List<String> {
        if (context.isBlank()) return emptyList()
        val tokens = context.split(' ').takeLast(4)
        val indices = IntArray(4)
        tokens.forEachIndexed { i, word -> indices[4 - tokens.size + i] = ids[word] ?: 1 }
        val hidden = FloatArray(64) { row ->
            var sum = 0
            for (t in 0..3) {
                val base = indices[t] * 32
                val col = row * 128 + t * 32
                for (j in 0..31) sum += embeddings.bytes[base + j] * projection.bytes[col + j]
            }
            tanh(sum * embeddings.scale * projection.scale + hiddenBias[row])
        }
        val scores = FloatArray(8) { Float.NEGATIVE_INFINITY }
        val best = IntArray(scores.size)
        for (i in 2 until words.size) {
            var dot = 0f
            for (j in hidden.indices) dot += hidden[j] * output.bytes[i * 64 + j]
            val score = dot * output.scale + outputBias[i]
            if (score <= scores.last()) continue
            var pos = scores.lastIndex
            while (pos > 0 && score > scores[pos-1]) {
                scores[pos] = scores[pos-1]
                best[pos] = best[pos-1]
                pos--
            }
            best[pos] = i
            scores[pos] = score
        }
        return best.map { words[it] }
    }
}
