package ru.traindriver.routes.speech

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Звук — в признаки, на которых учили словарь: 80 полос по высоте тона каждые 10 мс, как в Kaldi. */
object Fbank {
    const val RATE = 16_000
    const val BANDS = 80
    const val SHIFT = 160
    private const val LENGTH = 400
    private const val FFT = 512
    private const val LOW = 20f
    private const val HIGH = RATE / 2f - 400f
    private const val PRE_EMPHASIS = 0.97f
    /** Меньше этого в логарифм не берётся. */
    private const val FLOOR = 1.1920929e-7f

    private val WINDOW = FloatArray(LENGTH) { (0.5 - 0.5 * cos(2 * PI * it / (LENGTH - 1))).pow(0.85).toFloat() }
    private val COS = DoubleArray(FFT / 2) { cos(2 * PI * it / FFT) }
    private val SIN = DoubleArray(FFT / 2) { -sin(2 * PI * it / FFT) }

    private fun mel(frequency: Float) = 1127f * ln(1f + frequency / 700f)

    /** Для каждой полосы — первая точка спектра и веса. */
    private val FILTERS: List<Pair<Int, FloatArray>> = run {
        val low = mel(LOW)
        val step = (mel(HIGH) - low) / (BANDS + 1)
        List(BANDS) { band ->
            val left = low + band * step
            val center = left + step
            val right = center + step
            val points = (0 until FFT / 2).filter { mel(it * RATE.toFloat() / FFT).let { m -> m > left && m < right } }
            points.first() to FloatArray(points.size) { i ->
                val m = mel(points[i] * RATE.toFloat() / FFT)
                if (m <= center) (m - left) / (center - left) else (right - m) / (right - center)
            }
        }
    }

    fun frames(samples: Int) = (samples + SHIFT / 2) / SHIFT

    /** [frames] строк по [BANDS]; за краями звук отражается. */
    fun of(sound: ShortArray, size: Int = sound.size): FloatArray {
        val count = frames(size)
        val result = FloatArray(count * BANDS)
        val frame = FloatArray(LENGTH)
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        for (n in 0 until count) {
            val start = n * SHIFT + SHIFT / 2 - LENGTH / 2
            for (i in 0 until LENGTH) {
                var at = start + i
                while (at < 0 || at >= size) at = if (at < 0) -at - 1 else 2 * size - 1 - at
                frame[i] = sound[at] / 32768f
            }
            val mean = frame.average().toFloat()
            for (i in 0 until LENGTH) frame[i] -= mean
            for (i in LENGTH - 1 downTo 1) frame[i] -= PRE_EMPHASIS * frame[i - 1]
            frame[0] -= PRE_EMPHASIS * frame[0]
            re.fill(0.0)
            im.fill(0.0)
            for (i in 0 until LENGTH) re[i] = (frame[i] * WINDOW[i]).toDouble()
            fft(re, im)
            for ((band, filter) in FILTERS.withIndex()) {
                val (first, weights) = filter
                var energy = 0.0
                for (i in weights.indices) energy += weights[i] * (re[first + i] * re[first + i] + im[first + i] * im[first + i])
                result[n * BANDS + band] = ln(max(energy.toFloat(), FLOOR))
            }
        }
        return result
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        var j = 0
        for (i in 1 until FFT) {
            var bit = FFT shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val x = re[i]
                re[i] = re[j]
                re[j] = x
                val y = im[i]
                im[i] = im[j]
                im[j] = y
            }
        }
        var size = 2
        while (size <= FFT) {
            val half = size / 2
            val step = FFT / size
            for (start in 0 until FFT step size) for (k in 0 until half) {
                val a = start + k
                val b = a + half
                val c = COS[k * step]
                val s = SIN[k * step]
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            size *= 2
        }
    }
}
