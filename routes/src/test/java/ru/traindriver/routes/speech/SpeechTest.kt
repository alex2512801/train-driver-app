package ru.traindriver.routes.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SpeechTest {
    private fun tone(hertz: Double, seconds: Double, loud: Int = 8000) = ShortArray((Fbank.RATE * seconds).toInt()) { (loud * sin(2 * PI * hertz * it / Fbank.RATE)).toInt().toShort() }
    private val pieces = WordPieces(listOf("<blk> 0", "<sos/eos> 1", "<unk> 2", "▁ 3", "▁во 4", "семь 5", "▁семь 6", "▁сем 7", "ь 8", "я 9"))

    @Test fun bandsFollowThePitch() {
        fun loudest(hertz: Double) = Fbank.of(tone(hertz, 0.5)).let { all -> (0 until Fbank.BANDS).maxByOrNull { all[20 * Fbank.BANDS + it] }!! }
        assertEquals(50 * Fbank.BANDS, Fbank.of(tone(440.0, 0.5)).size)
        val bands = listOf(200.0, 440.0, 1000.0, 3000.0, 6000.0).map(::loudest)
        assertEquals(bands.sorted().distinct(), bands)
    }

    @Test fun piecesMakeWords() = assertEquals("восемь семья", pieces.text(listOf(4, 5, 7, 8, 9)))

    @Test fun unknownWordIsFined() {
        val known = KnownWords(listOf("семь", "Восемь двести"), penalty = 6f, bonus = 0f)
        fun fine(vararg tokens: Int): Float {
            var state = known.start
            var sum = 0f
            for (token in tokens) known.step(state, pieces[token]).let { (next, change) -> state = next; sum += change }
            return sum + known.finish(state)
        }
        assertEquals(0f, fine(4, 5, 7, 8), 0f)
        assertEquals(-6f, fine(7, 8, 9, 6), 0f)
        assertEquals(-6f, fine(7, 6), 0f)
        assertEquals(-6f, fine(6, 4), 0f)
    }

    /** На слух "семья" чуть вероятнее, но ждали "семь". */
    @Test fun knownWordWins() {
        val network = object : BeamSearch.Network {
            override fun decode(contexts: List<Pair<Int, Int>>) = contexts.map { floatArrayOf(it.second.toFloat()) }
            override fun join(frame: Int, decoded: List<FloatArray>) = Array(decoded.size) { row ->
                FloatArray(10) { -10f }.also {
                    val last = decoded[row][0].toInt()
                    it[0] = if (frame == 0 || last == 9) 0f else 1f
                    if (frame == 0) it[6] = 5f
                    if (frame == 1 && last == 6) it[9] = 2f
                }
            }
        }
        assertEquals("семья", pieces.text(BeamSearch(network, KnownWords(emptyList()), pieces).run(3)))
        assertEquals("семь", pieces.text(BeamSearch(network, KnownWords(listOf("семь")), pieces).run(3)))
    }

    private fun LongSpeech.say(sound: ShortArray, heard: MutableList<String>) = sound.toList().chunked(Fbank.RATE / 5).forEach {
        if (accept(it.toShortArray(), it.size)) heard.add(result())
        partial()
    }

    @Test fun speechIsCutAtPauses() {
        val sizes = mutableListOf<Double>()
        val speech = LongSpeech { _, size -> "${size.toDouble() / Fbank.RATE}".also { sizes.add(size.toDouble() / Fbank.RATE) } }
        val heard = mutableListOf<String>()
        speech.say(tone(0.0, 1.0) + tone(300.0, 2.0) + tone(0.0, 0.4) + tone(300.0, 1.0) + tone(0.0, 1.0) + tone(300.0, 1.0), heard)
        assertEquals(1, heard.size)
        assertEquals(5.2, heard.single().toDouble(), 0.3)
        assertEquals(1.2, speech.final().toDouble(), 0.3)
    }

    /** Без единой паузы и в ровном шуме ничего не пропадает. */
    @Test fun nothingIsLost() {
        for (loud in listOf(8000, 100)) {
            var total = 0.0
            val speech = LongSpeech { _, size -> "${size.toDouble() / Fbank.RATE}" }
            val heard = mutableListOf<String>()
            speech.say(tone(300.0, 2.0, loud / 2) + tone(300.0, 60.0, loud), heard)
            heard.add(speech.final())
            for (part in heard) total += part.toDouble()
            assertTrue("$heard", total in 61.0..62.1)
        }
    }

    @Test fun silenceIsNotRecognized() {
        val speech = LongSpeech { _, size -> "${size.toDouble() / Fbank.RATE}" }
        speech.say(tone(0.0, 60.0), mutableListOf())
        assertEquals("", speech.final())
        speech.say(tone(300.0, 1.0), mutableListOf())
        assertEquals(2.0, speech.final().toDouble(), 0.3)
        speech.reset()
        assertEquals("", speech.final())
    }
}
