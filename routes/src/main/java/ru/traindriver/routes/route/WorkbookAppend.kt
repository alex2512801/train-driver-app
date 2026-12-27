package ru.traindriver.routes.route

import java.io.File
import java.io.OutputStream

/** Дописывает поездки месяца в файл, который машинист ведёт в Excel. То, что вписано на листы с
 *  поездками, не меняется — кроме листов, которые он сам разрешил заменить. [routes] — поездки программы за [month]. */
class WorkbookAppend(file: File, private val month: String, routes: List<RouteEntry>, private val manual: Map<HourKind, Int> = emptyMap(), norms: EnergyNormTable? = null) {

    /** Почему в этот файл не дописать. */
    class NotSuitable(message: String) : Exception(message)

    /** [route] — поездка, какой она пишется в этот месяц; [sheet] — на какой лист. */
    class Item(val route: RouteEntry, val sheet: String, internal val finished: Boolean)

    private val workbook = XlsxTemplate(file)
    /** Новые поездки. */
    val added: List<Item>
    /** Есть и там, и тут, но записаны по-разному. */
    val changed: List<Item>
    /** Новые, но раньше последней поездки в файле: их место в середине, а отдых и часы таблица считает
     *  по порядку листов. */
    val late: List<RouteEntry>
    /** Листов для этих поездок в файле нет, их надо взять из образца. */
    val missingSheets: List<String>
    /** Часы, которые впишутся на лист 1: в файле их ещё нет. */
    val newHours: Map<HourKind, Int>
    /** Листы, где изменения состава вписала программа, а не машинист. */
    private val ownChanges: Set<String>
    /** В файле стоит другое: лист -> не меняется, но сказать надо. */
    val otherHours: Set<HourKind>

    init {
        if (RouteWorkbook.tripSheets(workbook) == 0) throw NotSuitable("Это не маршрутный лист: в файле нет листов «1», «Итог», «Данные».")
        val names = workbook.sheets.keys.filter { it.toIntOrNull() != null }.sortedBy { it.toInt() }
        RouteWorkbookReader.otherLayout(workbook, names.first()).let { if (it.isNotEmpty()) throw NotSuitable("Таблица другого образца, не совпали подписи: ${it.joinToString(", ")}.") }
        val cells = workbook.read(names, RouteWorkbook.blankCells().keys + RouteWorkbookReader.SETTINGS)
        ownChanges = cells.filterValues { RouteWorkbook.CHANGE_FORCE_TITLE in it }.keys
        val used = cells.filterValues { sheet -> sheet.keys.any { it !in RouteWorkbookReader.SETTINGS } }.keys
        val inFile = used.mapNotNull { name -> RouteWorkbookReader.date(cells.getValue(name)["B2"])?.let { name to RouteWorkbookReader.entry(cells.getValue(name), 0, it) } }.toMap()
        if (inFile.isNotEmpty() && inFile.values.none { MonthSplit.part(it, month) != null })
            throw NotSuitable("В этом файле поездки за другой месяц: ${inFile.values.map { MonthSplit.mainMonth(it) }.distinct().sorted().joinToString(", ") { "${MonthSplit.title(it).lowercase()} ${it.take(4)}" }}.")

        val pieces = routes.map { Item(MonthSplit.piece(it, month), "", MonthSplit.endsIn(it, month)) }
            .sortedWith(compareBy({ day(it.route) }, { it.route.yavka.ifBlank { "99" } }, { it.route.id }))
        val sheetOf = mutableMapOf<Long, String>()
        fun match(same: (Item, String, RouteEntry) -> Boolean) {
            for (item in pieces) if (item.route.id !in sheetOf)
                inFile.entries.find { (sheet, e) -> sheet !in sheetOf.values && same(item, sheet, e) }?.let { sheetOf[item.route.id] = it.key }
        }
        match { item, sheet, _ -> workbook.marks[sheet]?.substringBefore(':') == "${item.route.id}" }
        match { item, _, e -> day(item.route) == day(e) && item.route.yavka == e.yavka }
        // Явку в Excel могли поправить, но в двух поездках сразу быть нельзя.
        match { item, _, e -> MonthSplit.intervals(item.route).any { a -> MonthSplit.intervals(e).any { b -> a.start < b.end && b.start < a.end } } }

        changed = pieces.mapNotNull { item ->
            val sheet = sheetOf[item.route.id] ?: return@mapNotNull null
            val mark = RouteWorkbook.mark(item.route, item.finished)
            // С последней записи поездка в программе не менялась: всё, что на листе иначе, — правки в Excel.
            if (workbook.marks[sheet] == mark || same(item, cells.getValue(sheet))) null else Item(item.route, sheet, item.finished)
        }
        val new = pieces.filter { it.route.id !in sheetOf }
        val last = inFile.values.maxOfOrNull { startOf(it) }
        val (inOrder, early) = new.partition { last == null || startOf(it.route) >= last }
        late = early.map { it.route }
        val firstFree = (used.maxOfOrNull { it.toInt() } ?: 0) + 1
        added = inOrder.mapIndexed { i, item -> Item(item.route, "${firstFree + i}", item.finished) }
        missingSheets = added.map { it.sheet }.filter { it !in workbook.sheets }

        val written = HourKind.values().filter { it.cell != null }.associateWith { kind ->
            cells.values.sumOf { sheet -> (sheet[kind.cell] as? CellValue.Number)?.value?.let { Math.round(it * 24 * 60).toInt() } ?: 0 }
        }
        val own = manual.filter { (kind, minutes) -> kind.cell != null && minutes > 0 }
        newHours = if ("1" in used || added.any { it.sheet == "1" }) own.filterKeys { written[it] == 0 } else emptyMap()
        otherHours = own.filter { (kind, minutes) -> written[kind] != 0 && written[kind] != minutes }.keys
    }

    /** На листах поездок формула нормы ещё берёт не тот столбец: при записи исправится на всех сразу. */
    val wrongNorm: Boolean = workbook.sheets.any { (name, path) -> name.toIntOrNull() != null && NormRepair.isNeeded(workbook.part(path) ?: "") }

    /** Нормы, загруженные в "Базу данных", которых в файле ещё нет. */
    private val normCells = if (norms?.hasNewer == true) NormSheet.changes(workbook, norms.on(month)) else emptyMap()
    val newNorms: Boolean get() = normCells.isNotEmpty()

    val nothingToDo get() = !wrongNorm && !newNorms && added.isEmpty() && changed.isEmpty() && newHours.isEmpty()

    /** [template] — откуда взять недостающие листы. [replaceChanged] — заменить и листы [changed]. */
    fun write(out: OutputStream, template: File?, replaceChanged: Boolean) {
        val items = added + if (replaceChanged) changed else emptyList()
        val copier = if (missingSheets.isEmpty()) null else {
            val source = XlsxTemplate(requireNotNull(template) { "Нет таблицы-образца" })
            val absent = missingSheets.filter { it !in source.sheets }
            if (absent.isNotEmpty()) throw NotSuitable("В таблице-образце нет листа ${absent.first()}: выберите образец, где листов больше.")
            SheetCopier(workbook, source)
        }
        val sheets = missingSheets.associateWith { copier!!.sheet(it) }
        // Отвлечения и прочие часы и "вагоны" вписывают на листы руками: своих полей у поездки для них
        // нет, и замена их не трогает. Изменения состава — тоже, если в программе их у поездки нет.
        val byHand = HourKind.values().mapNotNull { it.cell }.toSet() + "T13"
        val trains = RouteWorkbook.STOPS.flatMap { row -> RouteWorkbookReader.TRAIN_CHANGES.map { "$it$row" } }.toSet()
        val changes = items.associate { item ->
            val kept = if (item.route.trainChanges.isEmpty() && item.sheet !in ownChanges) byHand + trains else byHand
            item.sheet to RouteWorkbook.cells(item.route, item.finished).filterKeys { cell -> item.sheet in sheets || cell !in kept }
        }.toMutableMap()
        if (newHours.isNotEmpty()) changes["1"] = changes["1"].orEmpty() + RouteWorkbook.manualCells(newHours)
        if (newNorms) changes[NormSheet.NAME] = normCells
        workbook.write(out, changes, recalculated = workbook.sheets.keys.filter { it == "Итог" || it.toIntOrNull() != null }.toSet(),
            added = sheets, styles = copier?.styles(), marked = items.associate { it.sheet to RouteWorkbook.mark(it.route, it.finished) })
    }

    /** На листе то же самое, что в программе. */
    private fun same(item: Item, sheet: Map<String, CellValue>): Boolean {
        val own = RouteWorkbook.cells(item.route, item.finished).filterValues { it != CellValue.Empty }
        fun read(cells: Map<String, CellValue>) = RouteWorkbookReader.entry(cells, 0, item.route.dateMillis)
        return day(item.route) == RouteWorkbookReader.date(sheet["B2"])?.let { day(it) } && read(own) == read(sheet) && forces(own) == forces(sheet)
    }

    /** Нажатие после изменений состава и то, что стоит только в штампе: в поездку это с листа не читается. */
    private fun forces(cells: Map<String, CellValue>) = (RouteWorkbook.CHANGE_FORCE_CELLS + RouteWorkbook.STAMP_CELLS).map { cell ->
        cells[cell].let { if (it is CellValue.Styled) it.value else it }.takeIf { it != CellValue.Empty }
    }

    private fun startOf(e: RouteEntry): Long = MonthSplit.intervals(e).minOfOrNull { it.start } ?: ((day(e) * 24 * 60) + (WorkTime.toMinutes(e.yavka) ?: 0))

    private fun day(e: RouteEntry) = day(e.dateMillis)

    private fun day(millis: Long) = Math.floorDiv(MoscowTime.wallClock(millis), 86_400_000L)
}
