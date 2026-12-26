package ru.traindriver.routes

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.max

/** Запись с микрофона в распознаватель. Своя, а не SpeechService из Vosk: тот отбирает микрофон, пока его
 *  поток ещё читает звук, и программа падает — при отмене, при автоматическом окончании, при занятом
 *  микрофоне. Здесь микрофон и распознаватель освобождает сам поток записи, когда закончит. */
class Dictation(private val speech: Speech, private val listener: Listener) {

    /** Распознаватель; все вызовы — из потока записи. */
    interface Speech {
        /** true — фраза закончена, её отдаст [result]. */
        fun accept(sound: ShortArray, count: Int): Boolean
        fun result(): String
        fun partial(): String
        fun final(): String
        fun reset()
        fun close()
    }

    /** Вызывается в главном потоке; после [cancel] — уже никогда. */
    interface Listener {
        fun onPartial(hypothesis: String)
        fun onResult(hypothesis: String)
        fun onFinal(hypothesis: String)
        fun onError(exception: Exception)
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var finishing = false
    @Volatile private var cancelled = false
    @Volatile private var resetting = false
    private var worker: Thread? = null

    fun start() {
        worker = thread(name = "dictation") {
            try {
                val last = record()
                tell { listener.onFinal(last) }
            } catch (e: Exception) {
                tell { listener.onError(e) }
            } finally {
                speech.close()
            }
        }
    }

    /** Договорили: последние слова придут в onFinal. */
    fun finish() {
        finishing = true
    }

    /** Больше ничего не нужно. Ждёт, пока микрофон освободится, — это доли секунды. */
    fun cancel() {
        cancelled = true
        worker?.join(WAIT_MS)
    }

    /** Забыть услышанное и слушать заново. */
    fun reset() {
        resetting = true
    }

    private fun resetIfAsked() {
        if (!resetting) return
        resetting = false
        speech.reset()
    }

    private fun tell(action: () -> Unit) {
        main.post { if (!cancelled) action() }
    }

    // Разрешение спрашивает VoiceInput.
    @SuppressLint("MissingPermission")
    private fun record(): String {
        val smallest = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(smallest, PORTION * 4))
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IOException(BUSY)
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException(BUSY)
            val sound = ShortArray(PORTION)
            while (!finishing && !cancelled) {
                val count = recorder.read(sound, 0, sound.size)
                if (count < 0) throw IOException(BUSY)
                resetIfAsked()
                if (speech.accept(sound, count)) speech.result().let { tell { listener.onResult(it) } }
                else speech.partial().let { tell { listener.onPartial(it) } }
            }
            recorder.stop()
            resetIfAsked()
            return speech.final()
        } finally {
            recorder.release()
        }
    }

    companion object {
        const val RATE = 16_000
        /** Пятая часть секунды. */
        private const val PORTION = RATE / 5
        private const val WAIT_MS = 1_000L
        private const val BUSY = "микрофон занят или недоступен. Если идёт разговор, закончите его и повторите"
    }
}
