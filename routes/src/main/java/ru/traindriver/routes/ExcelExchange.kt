package ru.traindriver.routes

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import ru.traindriver.routes.route.HourKind
import ru.traindriver.routes.route.MonthHoursStore
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RouteWorkbook
import ru.traindriver.routes.route.RouteWorkbookReader
import ru.traindriver.routes.route.RoutesStore
import ru.traindriver.routes.route.XlsxTemplate
import java.io.File
import kotlin.concurrent.thread

/** Выгрузка месяца в Excel и загрузка поездок из него. Образцом служит собственная таблица машиниста: он один раз
 *  указывает её на телефоне, и она хранится только в приложении. Создавать вместе с экраном. */
class ExcelExchange(private val activity: AppCompatActivity, private val onLoaded: (List<RouteEntry>) -> Unit) {

    private val template by lazy { File(activity.filesDir, "table_template.xlsx") }
    private val folder by lazy { File(activity.cacheDir, "excel") }
    private var afterTemplate: (() -> Unit)? = null

    private val pickTemplate = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) useTemplate(uri)
    }
    private val saveCopy = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        if (uri != null) copyTo(uri)
    }

    private val pickTrips = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) load(uris)
    }

    /** Поездки из заполненных таблиц — в список маршрутов; можно выбрать сразу несколько файлов. */
    fun startLoading() = pickTrips.launch(OPENABLE)

    /** Что нашлось в выбранных файлах. [problems] — что не загрузится и почему. */
    private class Found(val routes: Map<String, RouteEntry>, val problems: List<String>, val manual: Map<String, Map<HourKind, Int>>)

    private fun load(uris: List<Uri>) {
        val progress = AlertDialog.Builder(activity).setMessage("Читаю таблицы…").setCancelable(false).show()
        inBackground({
            val routes = linkedMapOf<String, RouteEntry>()
            val problems = mutableListOf<String>()
            val manual = mutableMapOf<String, Map<HourKind, Int>>()
            var nextId = System.currentTimeMillis()
            for ((i, uri) in uris.withIndex()) {
                if (uris.size > 1) activity.runOnUiThread { progress.setMessage("Читаю таблицу ${i + 1} из ${uris.size}…") }
                val result = runCatching { read(uri, nextId) }.getOrNull()
                val name = "«${nameOf(uri)}»"
                when {
                    result == null -> problems.add("$name: это не маршрутный лист.")
                    result.otherLayout.isNotEmpty() -> problems.add("$name: таблица другого образца, не совпали или не нашлись подписи: ${result.otherLayout.joinToString(", ")}.")
                    result.skipped.isNotEmpty() -> problems.add("$name: нет даты на листах ${result.skipped.joinToString(", ")}.")
                    result.unread.isNotEmpty() -> problems.add("$name: листы другого образца: ${result.unread.joinToString("; ")}.")
                    result.routes.isEmpty() -> problems.add("$name: нет заполненных поездок.")
                }
                result?.manual?.let { manual += it }
                nextId += result?.routes?.size ?: 0
                routes += RouteWorkbookReader.byKey(result?.routes ?: emptyList())
            }
            Found(RouteWorkbookReader.byKey(joined(routes.values.toList())), problems, manual)
        }, finished = { progress.dismiss() }) { confirm(it) }
    }

    /** Половины переходных поездок, если загружают таблицы обоих месяцев сразу. */
    private fun joined(routes: List<RouteEntry>): List<RouteEntry> = routes.fold(emptyList()) { done, route ->
        val i = done.indexOfFirst { MonthSplit.join(it, route) != null }
        if (i < 0) done + route else done.toMutableList().also { it[i] = MonthSplit.join(done[i], route)!! }
    }

    private fun read(uri: Uri, firstId: Long): RouteWorkbookReader.Result? {
        val copy = copyOf(uri)
        try {
            return RouteWorkbookReader.read(copy, firstId)
        } finally {
            copy.delete()
        }
    }

    private fun confirm(found: Found) {
        val problems = if (found.problems.isEmpty()) "" else "Не загрузится:\n" + found.problems.joinToString("\n")
        if (found.routes.isEmpty()) {
            message(problems)
            return
        }
        val stored = RoutesStore.loadAll(activity)
        val existing = RouteWorkbookReader.byKey(stored)
        // Половина переходной поездки: целая уже есть — пропустить, есть вторая половина — соединить.
        val halves = found.routes.filterValues { route -> stored.any { MonthSplit.isPieceOf(route, it) } }.keys
        val completed = (found.routes - halves).mapNotNull { (key, route) -> stored.firstNotNullOfOrNull { old -> MonthSplit.join(old, route)?.copy(id = old.id)?.keepingFilesOf(old) }?.let { key to it } }.toMap()
        val rest = found.routes - halves - completed.keys
        val added = rest.filterKeys { it !in existing }.values + completed.values
        val replaced = rest.mapNotNull { (key, route) -> existing[key]?.let { route.copy(id = it.id).keepingFilesOf(it) } }
        val days = found.routes.values.map { it.dateMillis }
        val format = MoscowTime.format("dd.MM.yyyy")
        val text = mutableListOf("Найдено поездок: ${found.routes.size}, с ${format.format(days.min())} по ${format.format(days.max())}.")
        if (replaced.isNotEmpty()) text.add("Уже есть в программе (те же дата и явка): ${replaced.size}. Если заменить, в них останется только то, что записано в таблице, и документы со снимками.")
        if (halves.isNotEmpty()) text.add("Переходные, которые в программе уже есть целиком: ${halves.size}. Они не изменятся.")
        if (problems.isNotEmpty()) text.add(problems)
        if (added.isEmpty() && replaced.isEmpty()) {
            message(text.joinToString("\n\n"))
            return
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Загрузить из Excel").setMessage(text.joinToString("\n\n")).setNegativeButton("Отмена", null)
        if (replaced.isEmpty()) dialog.setPositiveButton("Загрузить") { _, _ -> save(added, found.manual) } else {
            dialog.setPositiveButton("Заменить") { _, _ -> save(added + replaced, found.manual) }
            if (added.isNotEmpty()) dialog.setNeutralButton("Только новые (${added.size})") { _, _ -> save(added, found.manual) }
        }
        dialog.show()
    }

    private fun save(routes: List<RouteEntry>, manual: Map<String, Map<HourKind, Int>>) = inBackground({
        RoutesStore.saveAll(activity, routes)
        for ((month, hours) in manual) MonthHoursStore.addMissing(activity, month, hours)
    }) {
        onLoaded(routes)
        message("Загружено поездок: ${routes.size}.")
    }

    private fun nameOf(uri: Uri): String = runCatching {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "файл"

    private fun copyOf(uri: Uri): File {
        val copy = File(activity.cacheDir, "table_check.xlsx")
        requireNotNull(activity.contentResolver.openInputStream(uri)).use { input -> copy.outputStream().use { input.copyTo(it) } }
        return copy
    }

    /** [month] — месяц таблицы, например "2026-09"; от переходных поездок в неё идёт их часть. */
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
                pickTemplate.launch(OPENABLE)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun useTemplate(uri: Uri) = inBackground({
        val copy = copyOf(uri)
        val sheets = runCatching { RouteWorkbook.tripSheets(XlsxTemplate(copy)) }.getOrDefault(0)
        if (sheets > 0) copy.copyTo(template, overwrite = true)
        copy.delete()
        sheets
    }) { sheets ->
        if (sheets == 0) message(NOT_A_TABLE) else afterTemplate?.invoke()
    }

    private fun create(month: String, routes: List<RouteEntry>, then: (File) -> Unit) {
        Toast.makeText(activity, "Готовлю таблицу…", Toast.LENGTH_SHORT).show()
        inBackground({
            folder.deleteRecursively()
            folder.mkdirs()
            File(folder, "Маршруты $month.xlsx").also { file -> file.outputStream().use { 
                RouteWorkbook.write(template, routes.map { route -> MonthSplit.piece(route, month) }, it, unfinished = routes.filterNot { route -> MonthSplit.endsIn(route, month) }.map { route -> route.id }.toSet(),
                    manual = MonthHoursStore.load(activity, month))
            } }
        }, done = then)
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

    private fun <T> inBackground(work: () -> T, finished: () -> Unit = {}, done: (T) -> Unit) {
        thread {
            val result = runCatching(work)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                finished()
                result.onSuccess(done).onFailure { message("Не получилось: ${it.message ?: it}") }
            }
        }
    }

    private fun message(text: String) {
        AlertDialog.Builder(activity).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    private companion object {
        const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        val OPENABLE = arrayOf(MIME, "application/octet-stream")
        const val NOT_A_TABLE = "Это не маршрутный лист: в файле нет листов «1», «Итог», «Данные»."
    }
}
