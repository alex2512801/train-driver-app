package ru.traindriver.routes

import android.content.Context
import ru.traindriver.routes.speech.Recognizer
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Русский словарь распознавания речи, большая модель Vosk (Apache 2.0): бесплатный, работает в телефоне
 *  без интернета. Кладётся не в каждую сборку: поставленный один раз остаётся в телефоне и после
 *  обновлений. Если его нет ни в телефоне, ни в сборке, скачивается. */
object VoiceModel {
    const val SIZE_MB = 73
    private const val NAME = "vosk-zipformer-ru-2025-04-20"
    /** Прежний словарь, до 1.62. */
    private const val OLD_NAME = "vosk-model-small-ru-0.22"
    private const val ADDRESS = "https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-ru-int8-2025-04-20/resolve/641de8d322c05b9087ad2927ccda4bda3cccc159"
    /** Модель внутри приложения, если её положили в сборку. */
    private const val BUILT_IN = "voice.zip"

    internal class Part(val name: String, val size: Long, val sha256: String)

    private val PARTS = listOf(
        Part(Recognizer.ENCODER, 70_876_638, "eb6c12fbad810d5bc3e427802e604604c69b5943a91feebc43424dd09d9ec407"),
        Part(Recognizer.DECODER, 2_093_080, "dcbe1ffa0211e77ca6d3a80164df13fbda3ec00e47d12b9f449f89572df12136"),
        Part(Recognizer.JOINER, 259_417, "93f2e1d12b78d53e7802f1606488c14bb3d764b15fadf5ef6c022f6ba1fa40f7"),
        Part(Recognizer.PIECES, 6_388, "93bbbc0bae6b78c0bbb743d4aa9fded3bb5ff3aac5f0200e3a769a5a05e0fdf6")
    )

    private var loaded: Recognizer? = null

    // Копия в Google ограничена 25 МБ, модель туда попасть не должна.
    private fun folder(context: Context) = File(context.noBackupFilesDir, NAME)

    fun isReady(context: Context) = folder(context).isDirectory

    fun isBuiltIn(context: Context) = context.assets.list("").orEmpty().contains(BUILT_IN)

    /** Ставит модель из самого приложения, если она в нём есть; вызывать не в главном потоке. */
    @Synchronized
    fun installBuiltIn(context: Context) {
        if (isReady(context) || !isBuiltIn(context)) return
        ZipInputStream(context.assets.open(BUILT_IN).buffered()).use { zip ->
            install(context, { part ->
                if (zip.nextEntry?.name != part.name) throw IOException("неверный файл")
                zip
            }) { true }
        }
    }

    /** Загружает в память; вызывать не в главном потоке. */
    @Synchronized
    fun open(context: Context): Recognizer = loaded ?: Recognizer(folder(context)).also { loaded = it }

    /** Освобождает память, когда диктовать больше не будут. */
    @Synchronized
    fun close() {
        loaded?.close()
        loaded = null
    }

    /** [progress] получает проценты и возвращает false, если загрузку отменили. */
    fun download(context: Context, progress: (Int) -> Boolean) {
        var connection: HttpURLConnection? = null
        try {
            install(context, { part ->
                connection?.disconnect()
                val next = URL("$ADDRESS/${part.name}").openConnection() as HttpURLConnection
                connection = next
                next.connectTimeout = 20_000
                next.readTimeout = 30_000
                if (next.responseCode != HttpURLConnection.HTTP_OK) throw IOException("сайт ответил ${next.responseCode}")
                next.inputStream
            }, progress = progress)
        } finally {
            connection?.disconnect()
        }
    }

    /** Все файлы — по порядку из [open]; словарь появляется целиком или не появляется. */
    internal fun install(context: Context, open: (Part) -> InputStream, parts: List<Part> = PARTS, progress: (Int) -> Boolean) {
        val unpacked = File(context.noBackupFilesDir, "$NAME.tmp")
        val total = parts.sumOf { it.size }
        try {
            unpacked.deleteRecursively()
            unpacked.mkdirs()
            var done = 0L
            var shown = -1
            for (part in parts) {
                val input = open(part)
                val digest = MessageDigest.getInstance("SHA-256")
                File(unpacked, part.name).outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        done += count
                        val percent = (done * 100 / total).toInt()
                        if (percent != shown && !progress(percent)) return
                        shown = percent
                    }
                }
                if (digest.digest().joinToString("") { "%02x".format(it) } != part.sha256) throw IOException("файл повреждён")
            }
            folder(context).deleteRecursively()
            if (!unpacked.renameTo(folder(context))) throw IOException("не хватило места")
            File(context.noBackupFilesDir, OLD_NAME).deleteRecursively()
        } finally {
            unpacked.deleteRecursively()
        }
    }
}
