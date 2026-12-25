package ru.traindriver.routes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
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

    fun uri(context: Context, name: String): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file(context, name))

    /** Копирует выбранный файл к себе; ошибка с понятным текстом, если он не подходит. */
    fun add(context: Context, uri: Uri): String {
        val name = newName(context, if (context.contentResolver.getType(uri) == "application/pdf") PDF else ".jpg")
        val file = file(context, name)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)) { "файл не открылся" }.use { input -> file.outputStream().use { input.copyTo(it) } }
            if (isPdf(name)) require(file.length() <= MAX_BYTES) { "файл PDF больше 3 МБ" } else shrink(file)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return name
    }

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
        val routes = RoutesStore.loadAll(context) + listOfNotNull(RouteDraftStore.pending(context), RouteDraftStore.draft)
        val used = routes.flatMap { it.documents }.flatMap { it.files }.toSet()
        old.filter { it.name !in used }.forEach { it.delete() }
    }
}
