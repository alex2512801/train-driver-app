package ru.traindriver.routes

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RouteWorkbook
import ru.traindriver.routes.route.XlsxTemplate
import java.io.File
import kotlin.concurrent.thread

/** Выгрузка месяца в Excel. Образцом служит собственная таблица машиниста: он один раз
 *  указывает её на телефоне, и она хранится только в приложении. Создавать вместе с экраном. */
class ExcelExport(private val activity: AppCompatActivity) {

    private val template by lazy { File(activity.filesDir, "table_template.xlsx") }
    private val folder by lazy { File(activity.cacheDir, "excel") }
    private var afterTemplate: (() -> Unit)? = null

    private val pickTemplate = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) useTemplate(uri)
    }
    private val saveCopy = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        if (uri != null) copyTo(uri)
    }

    /** [month] — как назвать файл, например "2026-09". */
    fun start(month: String, routes: List<RouteEntry>) {
        if (!template.exists()) {
            askForTemplate { start(month, routes) }
            return
        }
        AlertDialog.Builder(activity).setTitle("Excel за месяц: поездок ${routes.size}")
            .setItems(arrayOf("Сохранить в телефон или на Диск", "Отправить (почта, мессенджер, Диск)", "Сменить таблицу-образец")) { _, which ->
                when (which) {
                    0 -> create(month, routes) { saveCopy.launch(it.name) }
                    1 -> create(month, routes) { share(it) }
                    else -> askForTemplate { start(month, routes) }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun askForTemplate(then: () -> Unit) {
        AlertDialog.Builder(activity).setTitle("Нужна ваша таблица")
            .setMessage("Выберите на телефоне файл маршрутного листа Excel (.xlsx). Подойдёт таблица за любой месяц: сам файл не изменится, программа возьмёт его как образец и запомнит.")
            .setPositiveButton("Выбрать файл") { _, _ ->
                afterTemplate = then
                pickTemplate.launch(arrayOf(MIME, "application/octet-stream"))
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun useTemplate(uri: Uri) = inBackground({
        val copy = File(activity.cacheDir, "table_check.xlsx")
        requireNotNull(activity.contentResolver.openInputStream(uri)).use { input -> copy.outputStream().use { input.copyTo(it) } }
        val sheets = runCatching { RouteWorkbook.tripSheets(XlsxTemplate(copy)) }.getOrDefault(0)
        if (sheets > 0) copy.copyTo(template, overwrite = true)
        copy.delete()
        sheets
    }) { sheets ->
        if (sheets == 0) message("Это не маршрутный лист: в файле нет листов «1», «Итог», «Данные».") else afterTemplate?.invoke()
    }

    private fun create(month: String, routes: List<RouteEntry>, then: (File) -> Unit) {
        Toast.makeText(activity, "Готовлю таблицу…", Toast.LENGTH_SHORT).show()
        inBackground({
            folder.deleteRecursively()
            folder.mkdirs()
            File(folder, "Маршруты $month.xlsx").also { file -> file.outputStream().use { RouteWorkbook.write(template, routes, it) } }
        }, then)
    }

    private fun share(file: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(MIME).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(send, "Отправить таблицу"))
    }

    private fun copyTo(uri: Uri) = inBackground({
        val file = requireNotNull(folder.listFiles()?.firstOrNull()) { "Файл не сохранился, повторите" }
        requireNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { output -> file.inputStream().use { it.copyTo(output) } }
    }) { message("Таблица сохранена.") }

    private fun <T> inBackground(work: () -> T, done: (T) -> Unit) {
        thread {
            val result = runCatching(work)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.onSuccess(done).onFailure { message("Не получилось: ${it.message ?: it}") }
            }
        }
    }

    private fun message(text: String) {
        AlertDialog.Builder(activity).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    private companion object {
        const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }
}
