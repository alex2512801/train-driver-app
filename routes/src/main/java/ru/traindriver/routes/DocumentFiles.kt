package ru.traindriver.routes

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RoutesStore
import java.io.File
import java.util.UUID

/** Снимки и файлы, вложенные в документы: лежат внутри приложения, в маршруте записаны их имена.
 *  Пределы те же, что в рабочей программе, чтобы вложения подошли и туда. */
object DocumentFiles {
    const val MAX_COUNT = 5
    private const val MAX_BYTES = 3 * 1024 * 1024L
    private const val MAX_SIDE = 3200
    private const val KEEP_UNUSED_MS = 24 * 60 * 60 * 1000L
    private const val PDF = ".pdf"

    private fun folder(context: Context) = File(context.filesDir, "documents")

    fun file(context: Context, name: String) = File(folder(context), name)

    fun newPhoto(context: Context): String = newName(context, ".jpg")

    private fun newName(context: Context, extension: String): String {
        folder(context).mkdirs()
        return "${UUID.randomUUID()}$extension"
    }

    fun isPdf(name: String) = name.endsWith(PDF)

    fun type(name: String) = if (isPdf(name)) "application/pdf" else "image/jpeg"

    /** [title] — под каким именем файл увидят в другой программе. */
    fun uri(context: Context, name: String, title: String = name): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file(context, name), title)

    fun extension(name: String) = if (isPdf(name)) PDF else ".jpg"

    /** Копия в папку "Загрузки", чтобы файл можно было выбрать из любой программы. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveToDownloads(context: Context, name: String, title: String) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, title)
            put(MediaStore.MediaColumns.MIME_TYPE, type(name))
        }
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)) { "папка «Загрузки» недоступна" }
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { output -> file(context, name).inputStream().use { it.copyTo(output) } }
    }

    /** Копирует выбранный файл к себе; ошибка с понятным текстом, если он не подходит. */
    fun add(context: Context, uri: Uri): String {
        val file = file(context, newName(context, ".jpg"))
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)) { "файл не открылся" }.use { input -> file.outputStream().use { input.copyTo(it) } }
            if (!hasPdfMark(file)) {
                shrink(file)
                return file.name
            }
            require(file.length() <= MAX_BYTES) { "файл PDF больше 3 МБ, передайте его снимком (JPG)" }
            val pdf = File(file.path.removeSuffix(".jpg") + PDF)
            check(file.renameTo(pdf)) { "файл не сохранился" }
            return pdf.name
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private fun hasPdfMark(file: File) = file.inputStream().use { input -> ByteArray(4).let { input.read(it) == 4 && String(it) == "%PDF" } }

    /** Снимок больше 3 МБ или не JPEG пережимается; поворот камеры сохраняется. */
    fun shrink(file: File) {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        require(size.outWidth > 0) { "это не снимок и не PDF" }
        if (size.outMimeType == "image/jpeg" && file.length() <= MAX_BYTES) return
        val image = requireNotNull(turned(file, decode(file, MAX_SIDE))) { "снимок не открылся" }
        val smaller = File(file.path + ".tmp")
        for (quality in listOf(85, 70, 50, 30)) {
            smaller.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            if (smaller.length() <= MAX_BYTES) break
        }
        check(smaller.renameTo(file)) { "снимок не сохранился" }
    }

    /** Уменьшенный снимок для показа в строке документа. */
    fun thumbnail(context: Context, name: String, side: Int): Bitmap? =
        file(context, name).let { runCatching { turned(it, decode(it, side * 2)) }.getOrNull() }

    /** Снимок не длиннее примерно [maxSide], повёрнутый как надо; null — не открылся. */
    fun upright(file: File, maxSide: Int): Bitmap? = turned(file, decode(file, maxSide))

    private fun decode(file: File, maxSide: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > maxSide) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun turned(file: File, image: Bitmap?): Bitmap? {
        val orientation = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) }.getOrDefault(0)
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return image
        }
        return image?.let { Bitmap.createBitmap(it, 0, 0, it.width, it.height, Matrix().apply { postRotate(degrees) }, true) }
    }

    /** Убирает файлы, которых нет ни в одном маршруте и ни в черновике. Сразу при удалении они не
     *  стираются: от изменений в маршруте ещё можно отказаться. */
    fun deleteUnused(context: Context, now: Long = System.currentTimeMillis()) {
        val old = folder(context).listFiles()?.filter { now - it.lastModified() > KEEP_UNUSED_MS } ?: return
        if (old.isEmpty()) return
        val routes = RoutesStore.loadAll(context) + RoutesStore.trash(context).map { it.route } + listOfNotNull(RouteDraftStore.pending(context), RouteDraftStore.draft)
        val used = routes.flatMap { it.documents }.flatMap { it.files }.toSet()
        old.filter { it.name !in used }.forEach { it.delete() }
    }
}
