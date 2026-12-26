package ru.traindriver.routes

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Снимки, которые CamScanner сохранил в галерею. Сам он готовый скан другой программе не отдаёт,
 *  поэтому после возвращения из него здесь ищут то, что появилось за это время. */
object ScannerGallery {
    const val PACKAGE = "com.intsig.camscanner"
    private const val FOLDER = "%camscanner%"

    val PERMISSION = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun isAllowed(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** [since] — в миллисекундах; по порядку съёмки. */
    fun since(context: Context, since: Long): List<Uri> {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val (where, values) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?)" to listOf(FOLDER, PACKAGE)
        else @Suppress("DEPRECATION") "${MediaStore.MediaColumns.DATA} LIKE ?" to listOf(FOLDER)
        return context.contentResolver.query(
            images, arrayOf(MediaStore.MediaColumns._ID), "$where AND ${MediaStore.MediaColumns.DATE_ADDED} >= ?",
            (values + (since / 1000).toString()).toTypedArray(), "${MediaStore.MediaColumns.DATE_ADDED}, ${MediaStore.MediaColumns._ID}"
        )?.use { found -> buildList { while (found.moveToNext()) add(ContentUris.withAppendedId(images, found.getLong(0))) } }.orEmpty()
    }
}
