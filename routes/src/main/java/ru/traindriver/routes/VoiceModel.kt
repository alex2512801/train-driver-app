package ru.traindriver.routes

import android.content.Context
import org.vosk.Model
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Русская модель распознавания речи Vosk: бесплатная, работает в телефоне без интернета.
 *  Большая, поэтому кладётся не в каждую сборку: поставленная один раз остаётся в телефоне и после
 *  обновлений. Если её нет ни в телефоне, ни в сборке, скачивается с сайта Vosk. */
object VoiceModel {
    const val SIZE_MB = 45
    private const val NAME = "vosk-model-small-ru-0.22"
    private const val ADDRESS = "https://alphacephei.com/vosk/models/$NAME.zip"
    /** Модель внутри приложения, если её положили в сборку. */
    private const val BUILT_IN = "voice.zip"
    private const val SHA256 = "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"

    private var loaded: Model? = null

    // Копия в Google ограничена 25 МБ, модель туда попасть не должна.
    private fun folder(context: Context) = File(context.noBackupFilesDir, NAME)

    fun isReady(context: Context) = folder(context).isDirectory

    fun isBuiltIn(context: Context) = context.assets.list("").orEmpty().contains(BUILT_IN)

    /** Ставит модель из самого приложения, если она в нём есть; вызывать не в главном потоке. */
    @Synchronized
    fun installBuiltIn(context: Context) {
        if (isReady(context) || !isBuiltIn(context)) return
        context.assets.open(BUILT_IN).use { install(context, it, 0, SHA256) { true } }
    }

    /** Загружает в память; вызывать не в главном потоке. */
    @Synchronized
    fun open(context: Context): Model = loaded ?: Model(folder(context).path).also { loaded = it }

    /** Освобождает память, когда диктовать больше не будут. */
    @Synchronized
    fun close() {
        loaded?.close()
        loaded = null
    }

    /** [progress] получает проценты и возвращает false, если загрузку отменили. */
    fun download(context: Context, progress: (Int) -> Boolean) {
        val connection = URL(ADDRESS).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("сайт ответил ${connection.responseCode}")
            connection.inputStream.use { install(context, it, connection.contentLength.toLong(), SHA256, progress) }
        } finally {
            connection.disconnect()
        }
    }

    internal fun install(context: Context, input: InputStream, size: Long, sha256: String, progress: (Int) -> Boolean) {
        val zip = File(context.cacheDir, "voice.zip")
        val unpacked = File(context.noBackupFilesDir, "$NAME.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            zip.outputStream().use { output ->
                val buffer = ByteArray(1 shl 16)
                var done = 0L
                var shown = -1
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    done += count
                    val percent = if (size > 0) (done * 100 / size).toInt() else 0
                    if (percent != shown && !progress(percent)) return
                    shown = percent
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw IOException("файл повреждён")
            unpacked.deleteRecursively()
            unzip(zip, unpacked)
            val model = unpacked.listFiles()?.singleOrNull { it.isDirectory } ?: throw IOException("в файле нет модели")
            folder(context).deleteRecursively()
            if (!model.renameTo(folder(context))) throw IOException("не хватило места")
        } finally {
            zip.delete()
            unpacked.deleteRecursively()
        }
    }

    private fun unzip(zip: File, target: File) = ZipInputStream(zip.inputStream().buffered()).use { input ->
        generateSequence { input.nextEntry }.forEach { entry ->
            val file = File(target, entry.name)
            if (!file.canonicalPath.startsWith(target.canonicalPath + File.separator)) throw IOException("неверный файл")
            if (entry.isDirectory) file.mkdirs() else {
                file.parentFile?.mkdirs()
                file.outputStream().use { input.copyTo(it) }
            }
        }
    }
}
