package ru.traindriver.routes

import android.content.Context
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
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.NormSheet
import ru.traindriver.routes.route.SimpleWorkbook
import ru.traindriver.routes.route.WorkTime
import ru.traindriver.routes.route.WorkbookAppend
import ru.traindriver.routes.route.XlsxTemplate
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipException
import kotlin.concurrent.thread

/** Выгрузка поездок в Excel и загрузка из него. Образцом для выгрузки месяца служит собственная таблица машиниста: он один раз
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

    private val pickMonthFile = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val (month, routes) = appending ?: return@registerForActivityResult
        if (uri != null) prepareAppend(month, routes, uri)
    }
    /** Для какого месяца выбирают файл или сохраняют новый. */
    private var appending: Pair<String, List<RouteEntry>>? = null
    private var savedMonth: String? = null
    private val monthFiles by lazy { activity.getSharedPreferences("month_files", Context.MODE_PRIVATE) }
    /** Файл месяца, каким он был до последней записи. */
    private val backup by lazy { File(activity.filesDir, "month_file_before.xlsx") }

    /** Поездки из заполненных таблиц — в список маршрутов; можно выбрать сразу несколько файлов. */
    fun startLoading() = pickTrips.launch(OPENABLE)

    /** Что нашлось в выбранных файлах. [problems] — что не загрузится и почему. */
    private class Found(val routes: Map<String, RouteEntry>, val problems: List<String>, val manual: Map<String, Map<HourKind, Int>>,
        /** Из простых таблиц: в них поездки целиком, см. [SimpleWorkbook]. */
        val copies: List<RouteEntry>)

    private fun load(uris: List<Uri>) {
        val progress = AlertDialog.Builder(activity).setMessage("Читаю таблицы…").setCancelable(false).show()
        inBackground({
            val routes = linkedMapOf<String, RouteEntry>()
            val problems = mutableListOf<String>()
            val manual = mutableMapOf<String, Map<HourKind, Int>>()
            val copies = linkedMapOf<Long, RouteEntry>()
            var nextId = System.currentTimeMillis()
            for ((i, uri) in uris.withIndex()) {
                if (uris.size > 1) activity.runOnUiThread { progress.setMessage("Читаю таблицу ${i + 1} из ${uris.size}…") }
                val name = "«${nameOf(uri)}»"
                val file = runCatching { copyOf(uri) }.getOrNull()
                val simple = runCatching { file?.let { SimpleWorkbook.read(it) } }
                if (simple.exceptionOrNull() is SimpleWorkbook.Broken) {
                    problems.add("$name: скрытый лист с данными испорчен, загрузить нельзя.")
                    continue
                }
                val copy = simple.getOrNull()
                if (copy != null) {
                    manual += copy.manual
                    copies += copy.routes.associateBy { it.id }
                    if (copy.routes.isEmpty()) problems.add("$name: нет поездок.")
                    continue
                }
                if (!BuildConfig.OWN_TABLE) {
                    problems.add("$name: это не таблица, которую сохранила программа.")
                    continue
                }
                val result = runCatching { file?.let { RouteWorkbookReader.read(it, nextId) } }.getOrNull()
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
            Found(RouteWorkbookReader.byKey(joined(routes.values.toList())), problems, manual, copies.values.toList())
        }, finished = { progress.dismiss() }) { if (it.copies.isEmpty()) confirm(it) else confirmCopies(it) }
    }

    /** Половины переходных поездок, если загружают таблицы обоих месяцев сразу. */
    private fun joined(routes: List<RouteEntry>): List<RouteEntry> = routes.fold(emptyList()) { done, route ->
        val i = done.indexOfFirst { MonthSplit.join(it, route) != null }
        if (i < 0) done + route else done.toMutableList().also { it[i] = MonthSplit.join(done[i], route)!! }
    }

    private fun confirmCopies(found: Found) {
        val result = SimpleWorkbook.compare(found.copies, RoutesStore.loadAll(activity))
        // Таблицы другого вида, выбранные вместе с этими, — следом.
        val rest = { if (found.routes.isNotEmpty() || found.problems.isNotEmpty()) confirm(Found(found.routes, found.problems, found.manual, emptyList())) }
        val text = mutableListOf("Направлений в файле: ${found.copies.size}.")
        if (result.added.isNotEmpty()) text.add("Новых: ${result.added.size}.")
        if (result.same > 0) text.add("Уже есть в программе, такие же: ${result.same}.")
        if (result.changed.isNotEmpty()) text.add("В программе записаны иначе: ${result.changed.size}. Если заменить, станет как в файле, снимки документов останутся.")
        text.add("Загружается то, что сохранила программа. Если таблицу правили в Excel, правки не загрузятся.")
        val dialog = AlertDialog.Builder(activity).setTitle("Загрузить из Excel").setMessage(text.joinToString("\n\n"))
        if (result.added.isEmpty() && result.changed.isEmpty()) dialog.setPositiveButton("Понятно") { _, _ -> save(emptyList(), found.manual, quiet = true, then = rest) } else {
            dialog.setNegativeButton("Отмена", null)
            if (result.changed.isEmpty()) dialog.setPositiveButton("Загрузить") { _, _ -> save(result.added, found.manual, then = rest) } else {
                dialog.setPositiveButton("Заменить") { _, _ -> save(result.added + result.changed, found.manual, then = rest) }
                if (result.added.isNotEmpty()) dialog.setNeutralButton("Только новые (${result.added.size})") { _, _ -> save(result.added, found.manual, then = rest) }
            }
        }
        dialog.show()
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
        val text = mutableListOf("Найдено маршрутов: ${found.routes.size}, с ${format.format(days.min())} по ${format.format(days.max())}.")
        if (replaced.isNotEmpty()) text.add("Уже есть в программе (те же дата и явка): ${replaced.size}. Если заменить, в них останется только то, что записано в таблице, документы со снимками и комментарии к остановкам.")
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

    private fun save(routes: List<RouteEntry>, manual: Map<String, Map<HourKind, Int>>, quiet: Boolean = false, then: () -> Unit = {}) = inBackground({
        if (routes.isNotEmpty()) RoutesStore.saveAll(activity, routes)
        for ((month, hours) in manual) MonthHoursStore.addMissing(activity, month, hours)
    }) {
        if (!quiet) {
            onLoaded(routes)
            message("Загружено маршрутов: ${routes.size}.")
        }
        then()
    }

    private fun nameOf(uri: Uri): String = runCatching {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "файл"

    private fun copyOf(uri: Uri): File {
        val copy = File(activity.cacheDir, "table_check.xlsx")
        readTo(uri, copy)
        return copy
    }

    /** Вписать новые поездки в файл месяца, который машинист правит в Excel сам. Файл выбирают один раз. */
    fun startAppending(month: String, routes: List<RouteEntry>) {
        appending = month to routes
        val linked = monthFiles.getString(month, null)?.let { Uri.parse(it) }
        val title = "${MonthSplit.title(month)} ${month.take(4)}"
        if (linked == null) {
            AlertDialog.Builder(activity).setTitle("Дописать в мой файл")
                .setMessage("Выберите файл Excel за $title: программа впишет в него только новые поездки, а листы прежних не тронет. Если файла ещё нет, создайте новый. Файл запомнится.")
                .setPositiveButton("Выбрать файл") { _, _ -> pickMonthFile.launch(OPENABLE) }
                .setNeutralButton("Создать новый") { _, _ -> createLinked(month, routes) }
                .setNegativeButton("Отмена", null)
                .show()
            return
        }
        AlertDialog.Builder(activity).setTitle(title)
            .setItems(arrayOf("Дописать в «${nameOf(linked)}»", "Выбрать другой файл", "Создать новый файл")) { _, which ->
                when (which) {
                    0 -> prepareAppend(month, routes, linked)
                    1 -> pickMonthFile.launch(OPENABLE)
                    else -> createLinked(month, routes)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun createLinked(month: String, routes: List<RouteEntry>) {
        if (!template.exists()) {
            askForTemplate { createLinked(month, routes) }
            return
        }
        create(month, routes) {
            savedMonth = month
            saveCopy.launch(it.name)
        }
    }

    /** Запомнить файл месяца; разрешение на него остаётся и после перезапуска программы. */
    private fun link(month: String, uri: Uri) {
        runCatching { activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        monthFiles.edit().putString(month, uri.toString()).apply()
    }

    private fun prepareAppend(month: String, routes: List<RouteEntry>, uri: Uri) {
        Toast.makeText(activity, "Читаю файл…", Toast.LENGTH_SHORT).show()
        inBackground({
            val file = File(activity.cacheDir, "month_file.xlsx")
            try {
                readTo(uri, file)
            } catch (e: Exception) {
                throw IOException("файл не открывается. Возможно, его удалили или перенесли — выберите его заново", e)
            }
            val append = try {
                WorkbookAppend(file, month, routes, MonthHoursStore.load(activity, month), EnergyNormTable.load(activity))
            } catch (e: ZipException) {
                throw IOException(NOT_A_TABLE, e)
            }
            file to append
        }) { (file, append) ->
            link(month, uri)
            confirmAppend(uri, file, append) { prepareAppend(month, routes, uri) }
        }
    }

    private fun confirmAppend(uri: Uri, file: File, append: WorkbookAppend, again: () -> Unit) {
        val day = MoscowTime.format("dd.MM")
        fun list(items: List<WorkbookAppend.Item>) = items.joinToString("\n") { "${day.format(it.route.dateMillis)}, лист ${it.sheet}" }
        val text = mutableListOf<String>()
        if (append.added.isNotEmpty()) text.add("Впишутся новые поездки:\n${list(append.added)}")
        if (append.newHours.isNotEmpty()) text.add("Впишутся на лист 1: ${append.newHours.entries.joinToString(", ") { "${it.key.title.lowercase()} ${WorkTime.format(it.value)}" }}.")
        if (append.changed.isNotEmpty()) text.add("В файле и в программе записаны по-разному:\n${list(append.changed)}\nЕсли заменить, на этих листах будет то, что в программе, а ваши правки в полях поездки пропадут.")
        if (append.late.isNotEmpty()) text.add("Не впишутся: ${append.late.joinToString(", ") { day.format(it.dateMillis) }}. Они раньше последней поездки в файле, а таблица считает часы и отдых по порядку листов. Чтобы они встали на место, загрузите файл в программу и выгрузите месяц заново.")
        if (append.otherHours.isNotEmpty()) text.add("Не изменятся, хотя в программе другие: ${append.otherHours.joinToString(", ") { it.title.lowercase() }}.")
        if (append.wrongNorm) text.add("На всех листах исправится формула нормы электроэнергии: сейчас она берёт цифру из соседнего столбца. Норма, экономия и итоги пересчитаются.")
        if (append.newNorms) text.add("На лист «${NormSheet.NAME}» впишутся нормы из «Базы данных».")
        if (append.nothingToDo) {
            message((listOf("Дописывать нечего: в файле «${nameOf(uri)}» уже всё есть.".takeIf { append.late.isEmpty() }) + text).filterNotNull().joinToString("\n\n"))
            return
        }
        if (append.missingSheets.isNotEmpty() && !template.exists()) {
            askForTemplate(again)
            return
        }
        text.add((if (append.wrongNorm || append.newNorms) "Больше на других листах ничего не изменится." else "Остальные листы не изменятся.") + " Если файл открыт в Excel, сначала закройте его.")
        val dialog = AlertDialog.Builder(activity).setTitle("«${nameOf(uri)}»").setMessage(text.joinToString("\n\n")).setNegativeButton("Отмена", null)
        val hasNew = append.added.isNotEmpty() || append.newHours.isNotEmpty()
        if (hasNew || append.wrongNorm || append.newNorms) dialog.setPositiveButton(if (!hasNew) "Обновить нормы" else if (append.changed.isEmpty()) "Дописать" else "Только новые") { _, _ -> append(uri, file, append, false) }
        if (append.changed.isNotEmpty()) dialog.setNeutralButton(if (hasNew) "Новые и заменить" else "Заменить") { _, _ -> append(uri, file, append, true) }
        dialog.show()
    }

    private fun append(uri: Uri, file: File, append: WorkbookAppend, replace: Boolean) {
        Toast.makeText(activity, "Записываю…", Toast.LENGTH_SHORT).show()
        inBackground({
            val ready = File(activity.cacheDir, "month_file_new.xlsx")
            ready.outputStream().use { append.write(it, template.takeIf { t -> t.exists() }, replace) }
            // Готовый файл читается, и прочитанный раньше за это время никто не изменил.
            checkNotNull(RouteWorkbookReader.read(ready, 1)) { "Таблица не собралась" }
            val now = File(activity.cacheDir, "month_file_now.xlsx")
            readTo(uri, now)
            if (!now.readBytes().contentEquals(file.readBytes())) throw IOException("файл за это время изменился, повторите")
            file.copyTo(backup, overwrite = true)
            overwrite(uri, ready)
        }) {
            val fixed = if (append.wrongNorm) "Формула нормы исправлена на всех листах. " else ""
            val norms = if (append.newNorms) "Нормы на листе «${NormSheet.NAME}» обновлены. " else ""
            val count = append.added.size + if (replace) append.changed.size else 0
            AlertDialog.Builder(activity).setMessage("Готово. " + (if (count > 0) "Записано маршрутов: $count. " else "") + fixed + norms + "Файл: «${nameOf(uri)}».")
                .setPositiveButton("Понятно", null)
                .setNeutralButton("Вернуть как было") { _, _ -> inBackground({ overwrite(uri, backup) }) { message("Файл снова такой, каким был.") } }
                .show()
        }
    }

    /** Записать и сверить; если записалось не то, вернуть прежнее содержимое. */
    private fun overwrite(uri: Uri, new: File) {
        fun put(from: File) = requireNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { output -> from.inputStream().use { it.copyTo(output) } }
        val check = File(activity.cacheDir, "month_file_check.xlsx")
        val written = try {
            put(new)
            readTo(uri, check)
            check.readBytes().contentEquals(new.readBytes())
        } catch (e: SecurityException) {
            throw IOException("этот файл открыт только для чтения. Сохраните его в память телефона и выберите заново", e)
        } catch (e: IOException) {
            false
        }
        if (!written) {
            runCatching { put(backup) }
            throw IOException("файл не записался, в нём оставлено прежнее. Проверьте свободное место и повторите")
        }
    }

    private fun readTo(uri: Uri, file: File) {
        requireNotNull(activity.contentResolver.openInputStream(uri)).use { input -> file.outputStream().use { input.copyTo(it) } }
    }

    /** Простая таблица без образца; она же — полная копия. [name] — имя файла, [months] — за какие месяцы итоги. */
    fun startSimple(name: String, routes: List<RouteEntry>, months: List<String>) {
        fun create(then: (File) -> Unit) = create("$name.xlsx", then) { out ->
            SimpleWorkbook.write(out, routes, months, RoutesStore.loadAll(activity), months.associateWith { MonthHoursStore.load(activity, it) }.filterValues { it.isNotEmpty() }, EnergyNormTable.load(activity))
        }
        AlertDialog.Builder(activity).setTitle("${if (BuildConfig.OWN_TABLE) "Простая таблица" else "Excel"}: направлений ${routes.size}")
            .setItems(arrayOf("Сохранить в телефон или на Диск", "Отправить (почта, мессенджер, Диск)")) { _, which ->
                if (which == 0) create {
                    savedMonth = null
                    saveCopy.launch(it.name)
                } else create { share(it) }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** [month] — месяц таблицы, например "2026-09"; от переходных поездок в неё идёт их часть. */
    fun start(month: String, routes: List<RouteEntry>) {
        if (!template.exists()) {
            askForTemplate { start(month, routes) }
            return
        }
        AlertDialog.Builder(activity).setTitle("Excel за месяц: маршрутов ${routes.size}")
            .setItems(arrayOf("Сохранить в телефон или на Диск", "Отправить (почта, мессенджер, Диск)", "Сменить таблицу-образец")) { _, which ->
                when (which) {
                    0 -> create(month, routes) {
                        savedMonth = null
                        saveCopy.launch(it.name)
                    }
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

    private fun create(month: String, routes: List<RouteEntry>, then: (File) -> Unit) = create("Маршруты $month.xlsx", then) {
        RouteWorkbook.write(template, routes.map { route -> MonthSplit.piece(route, month) }, it, unfinished = routes.filterNot { route -> MonthSplit.endsIn(route, month) }.map { route -> route.id }.toSet(),
            manual = MonthHoursStore.load(activity, month), norms = EnergyNormTable.load(activity).takeIf { norms -> norms.hasNewer }?.on(month))
    }

    private fun create(name: String, then: (File) -> Unit, write: (OutputStream) -> Unit) {
        Toast.makeText(activity, "Готовлю таблицу…", Toast.LENGTH_SHORT).show()
        inBackground({
            folder.deleteRecursively()
            folder.mkdirs()
            File(folder, name).also { file -> file.outputStream().use(write) }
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
    }) {
        val month = savedMonth
        savedMonth = null
        if (month == null) message("Таблица сохранена.") else {
            link(month, uri)
            message("Файл создан, и программа его запомнила. После следующей поездки нажмите «Дописать в мой файл».")
        }
    }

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
