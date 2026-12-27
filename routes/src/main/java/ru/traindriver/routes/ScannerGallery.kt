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

    /** На Android 14 можно разрешить только выбранные фото: новый скан среди них не появится, это не доступ. */
    private const val PARTIAL = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
    val PERMISSIONS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) arrayOf(PERMISSION, PARTIAL) else arrayOf(PERMISSION)

    fun isAllowed(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Новое в галерее: [sure] — точно от CamScanner, иначе неизвестно чьё и надо спросить. */
    class Found(val uris: List<Uri>, val sure: Boolean)

    /** [since] — в миллисекундах; по порядку съёмки. */
    fun since(context: Context, since: Long): Found {
        val own = find(context, since, onlyScanner = true)
        return if (own.isNotEmpty()) Found(own, true) else Found(find(context, since, onlyScanner = false), false)
    }

    private fun find(context: Context, since: Long, onlyScanner: Boolean): List<Uri> {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val (where, values) = if (!onlyScanner) "${MediaStore.MediaColumns.SIZE} > 0" to emptyList()
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?)" to listOf(FOLDER, FOLDER, PACKAGE)
        else @Suppress("DEPRECATION") "${MediaStore.MediaColumns.DATA} LIKE ?" to listOf(FOLDER)
        return context.contentResolver.query(
            images, arrayOf(MediaStore.MediaColumns._ID), "$where AND ${MediaStore.MediaColumns.DATE_ADDED} >= ?",
            (values + (since / 1000).toString()).toTypedArray(), "${MediaStore.MediaColumns.DATE_ADDED}, ${MediaStore.MediaColumns._ID}"
        )?.use { found -> buildList { while (found.moveToNext()) add(ContentUris.withAppendedId(images, found.getLong(0))) } }.orEmpty()
    }
}
