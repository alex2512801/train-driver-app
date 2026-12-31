package ru.traindriver.routes.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Большой русский словарь Vosk (Apache 2.0) на движке ONNX Runtime: работает в телефоне без интернета. */
class Recognizer(folder: File, threads: Int = Runtime.getRuntime().availableProcessors().div(2).coerceIn(1, 4)) : Closeable {
    private val environment = OrtEnvironment.getEnvironment()
    private val encoder = session(folder, ENCODER, threads)
    private val decoder = session(folder, DECODER, 1)
    private val joiner = session(folder, JOINER, 1)
    private val pieces = WordPieces(File(folder, PIECES).readLines())

    private fun session(folder: File, name: String, threads: Int) = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        // Иначе потоки ждут работу вхолостую: греют телефон и мешают друг другу.
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        environment.createSession(File(folder, name).path, options)
    }

    private var closed = false

    /** "" и тогда, когда память уже освободили. */
    @Synchronized
    fun recognize(sound: ShortArray, size: Int, known: KnownWords): String {
        if (closed || size < SHORTEST) return ""
        val frames = Fbank.frames(size)
        tensor(Fbank.of(sound, size), 1, frames.toLong(), Fbank.BANDS.toLong()).use { x ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(frames.toLong())), longArrayOf(1)).use { length ->
                encoder.run(mapOf("x" to x, "x_lens" to length)).use { result ->
                    val encoded = (result[0] as OnnxTensor).floatBuffer
                    val steps = encoded.remaining() / SIZE
                    return pieces.text(BeamSearch(Network(encoded), known, pieces).run(steps))
                }
            }
        }
    }

    private inner class Network(private val encoded: FloatBuffer) : BeamSearch.Network {
        override fun decode(contexts: List<Pair<Int, Int>>): List<FloatArray> {
            val input = LongBuffer.allocate(contexts.size * 2)
            for ((first, second) in contexts) input.put(first.toLong()).put(second.toLong())
            input.rewind()
            OnnxTensor.createTensor(environment, input, longArrayOf(contexts.size.toLong(), 2)).use { y ->
                decoder.run(mapOf("y" to y)).use { result ->
                    val out = (result[0] as OnnxTensor).floatBuffer
                    return contexts.map { FloatArray(SIZE).also { row -> out.get(row) } }
                }
            }
        }

        override fun join(frame: Int, decoded: List<FloatArray>): Array<FloatArray> {
            val sound = FloatArray(SIZE).also { row -> encoded.duplicate().apply { position(frame * SIZE) }.get(row) }
            val left = FloatArray(decoded.size * SIZE)
            val right = FloatArray(decoded.size * SIZE)
            decoded.forEachIndexed { i, row ->
                sound.copyInto(left, i * SIZE)
                row.copyInto(right, i * SIZE)
            }
            tensor(left, decoded.size.toLong(), SIZE.toLong()).use { a ->
                tensor(right, decoded.size.toLong(), SIZE.toLong()).use { b ->
                    joiner.run(mapOf("encoder_out" to a, "decoder_out" to b)).use { result ->
                        val out = (result[0] as OnnxTensor).floatBuffer
                        val width = out.remaining() / decoded.size
                        return Array(decoded.size) { FloatArray(width).also { row -> out.get(row) } }
                    }
                }
            }
        }
    }

    private fun tensor(values: FloatArray, vararg shape: Long) = OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape)

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        encoder.close()
        decoder.close()
        joiner.close()
    }

    companion object {
        const val ENCODER = "encoder.int8.onnx"
        const val DECODER = "decoder.onnx"
        const val JOINER = "joiner.int8.onnx"
        const val PIECES = "tokens.txt"
        private const val SIZE = 512
        /** Короче трети секунды — не слово. */
        private const val SHORTEST = Fbank.RATE / 3
    }
}
