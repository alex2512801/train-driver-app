package ru.traindriver.routes.speech

import ru.traindriver.routes.Dictation
import kotlin.math.max
import kotlin.math.sqrt

/** Длинная речь — кусками: распознаватель слушает готовую запись, поэтому фраза делится по паузам, а пока её
 *  говорят, показывается предварительный текст. */
class LongSpeech(private val recognize: (ShortArray, Int) -> String) : Dictation.Speech {

    constructor(recognizer: Recognizer, known: KnownWords) : this({ sound, size -> recognizer.recognize(sound, size, known) })

    private var sound = ShortArray(RATE * 30)
    private var size = 0
    /** Громкость порций текущего куска. */
    private val loudness = mutableListOf<Float>()
    /** Громкость последних секунд — по ней видно, как громко говорят. */
    private val recent = ArrayDeque<Float>()
    private var preview = ""
    private var previewSize = 0
    private var previewCost = 0L
    private var ready = ""

    override fun accept(sound: ShortArray, count: Int): Boolean {
        if (count == 0) return false
        if (size + count > this.sound.size) this.sound = this.sound.copyOf(max(this.sound.size * 2, size + count))
        sound.copyInto(this.sound, size, 0, count)
        size += count
        var sum = 0.0
        for (i in 0 until count) sum += sound[i].toDouble() * sound[i]
        val loud = sqrt(sum / count).toFloat()
        loudness.add(loud)
        recent.addLast(loud)
        if (recent.size > RECENT) recent.removeFirst()

        if (loudness.all { it <= QUIET }) {
            // Пока совсем тихо, запись не копится. По сравнению с шумом выбрасывать нельзя: пропадает речь.
            if (loudness.size > KEEP) cut(loudness.size - KEEP)
            return false
        }
        val quiet = loudness.takeLastWhile { !isSpeech(it) }.size
        if (quiet >= PAUSE && quiet < loudness.size) {
            finish(loudness.size)
            return ready.isNotEmpty()
        }
        if (loudness.size >= LONGEST) {
            // Говорят без пауз или кругом шумно: режется в самом тихом месте второй половины.
            finish((LONGEST / 2 until LONGEST).minByOrNull { loudness[it] }!! + 1)
            return ready.isNotEmpty()
        }
        return false
    }

    private fun isSpeech(loud: Float) = loud > max(recent.max() * PAUSE_LOUDNESS, QUIET)

    /** Распознать первые [portions] порций и забыть их. */
    private fun finish(portions: Int) {
        ready = recognize(sound, portions * size / loudness.size)
        cut(portions)
    }

    private fun cut(portions: Int) {
        val from = portions * size / loudness.size
        sound.copyInto(sound, 0, from, size)
        size -= from
        loudness.subList(0, portions).clear()
        preview = ""
        previewSize = 0
    }

    override fun result(): String = ready.also { ready = "" }

    override fun partial(): String {
        // Чем медленнее телефон, тем реже показывается предварительный текст.
        val fresh = (size - previewSize) * 1000L / RATE
        if (loudness.any { isSpeech(it) } && fresh > max(PREVIEW_MS, previewCost * 2)) {
            val from = System.nanoTime()
            preview = recognize(sound, size)
            previewCost = (System.nanoTime() - from) / 1_000_000
            previewSize = size
        }
        return preview
    }

    /** В полной тишине распознаватель слышит то, чего не было. */
    override fun final(): String = if (loudness.all { it <= QUIET }) "" else recognize(sound, size)

    override fun reset() {
        size = 0
        loudness.clear()
        preview = ""
        previewSize = 0
        ready = ""
    }

    /** Распознаватель один на всё приложение и остаётся в памяти. */
    override fun close() = Unit

    private companion object {
        const val RATE = Fbank.RATE
        /** Порции — по 0,2 секунды: пауза 0,8 с, самый длинный кусок 24 с, громкость речи — по последним 10 с. */
        const val PAUSE = 4
        const val LONGEST = 120
        const val RECENT = 50
        /** Столько тишины остаётся перед речью. */
        const val KEEP = 5
        /** Во сколько раз пауза тише речи. */
        const val PAUSE_LOUDNESS = 0.12f
        const val QUIET = 60f
        const val PREVIEW_MS = 1_000L
    }
}
