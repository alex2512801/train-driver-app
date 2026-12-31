package ru.traindriver.routes.speech

import kotlin.math.exp
import kotlin.math.ln

/** Выбор самого вероятного текста: на каждом шаге остаются [WIDTH] лучших вариантов. */
class BeamSearch(private val network: Network, private val known: KnownWords, private val pieces: WordPieces) {

    interface Network {
        /** По двум последним кусочкам каждого варианта. */
        fun decode(contexts: List<Pair<Int, Int>>): List<FloatArray>
        /** Насколько подходит каждый кусочек на шаге [frame]; строка — вариант. */
        fun join(frame: Int, decoded: List<FloatArray>): Array<FloatArray>
    }

    private class Variant(val tokens: List<Int>, val score: Double, val word: KnownWords.State)

    fun run(frames: Int): List<Int> {
        val decoded = HashMap<Pair<Int, Int>, FloatArray>()
        var variants = listOf(Variant(emptyList(), 0.0, known.start))
        for (frame in 0 until frames) {
            val contexts = variants.map { context(it.tokens) }
            val missing = contexts.filter { it !in decoded }.distinct()
            if (missing.isNotEmpty()) network.decode(missing).forEachIndexed { i, value -> decoded[missing[i]] = value }
            val rows = network.join(frame, contexts.map { decoded.getValue(it) })
            val best = java.util.PriorityQueue<Triple<Double, Int, Int>>(compareBy { it.first })
            rows.forEachIndexed { at, row ->
                val norm = logSum(row)
                for (token in row.indices) {
                    val score = variants[at].score + row[token] - norm
                    if (best.size < WIDTH) best.add(Triple(score, at, token)) else if (score > best.peek()!!.first) {
                        best.poll()
                        best.add(Triple(score, at, token))
                    }
                }
            }
            // Один и тот же текст мог получиться разными путями: вероятности складываются.
            val merged = LinkedHashMap<List<Int>, Variant>()
            for ((score, at, token) in best) {
                val old = variants[at]
                val variant = if (token == BLANK || token == UNKNOWN) Variant(old.tokens, score, old.word) else {
                    val (word, change) = known.step(old.word, pieces[token])
                    Variant(old.tokens + token, score + change, word)
                }
                val same = merged[variant.tokens]
                merged[variant.tokens] = if (same == null) variant else Variant(variant.tokens, logAdd(same.score, variant.score), variant.word)
            }
            variants = merged.values.toList()
        }
        return variants.maxByOrNull { (it.score + known.finish(it.word)) / (it.tokens.size + CONTEXT) }!!.tokens
    }

    private fun context(tokens: List<Int>) = (tokens.getOrNull(tokens.size - 2) ?: if (tokens.isEmpty()) NOTHING else BLANK) to (tokens.lastOrNull() ?: BLANK)

    private fun logSum(row: FloatArray): Double {
        val top = row.maxOrNull()!!
        var sum = 0.0
        for (value in row) sum += exp((value - top).toDouble())
        return top + ln(sum)
    }

    private fun logAdd(a: Double, b: Double) = maxOf(a, b) + ln(1 + exp(minOf(a, b) - maxOf(a, b)))

    companion object {
        const val WIDTH = 8
        private const val CONTEXT = 2
        private const val BLANK = 0
        private const val UNKNOWN = 2
        /** Начало: перед первым кусочком ничего не было. */
        private const val NOTHING = -1
    }
}
