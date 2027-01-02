package ru.traindriver.routes.route

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.round

/** Простая таблица Excel: у каждого месяца свой лист, одна строка — одно направление. Образец не нужен, понятна любому. На скрытом листе
 *  лежат сами данные целиком, поэтому файл — ещё и копия, из которой всё загружается обратно. */
object SimpleWorkbook {
    private const val DATA_SHEET = "Данные программы"
    private const val DATA_MARK = "Для загрузки обратно в программу, не изменяйте."
    /** В ячейку Excel помещается 32767 знаков. */
    private const val CHUNK = 30_000

    /** Поездки из такого файла и часы, вписанные вручную, по месяцам. */
    class Copy(val routes: List<RouteEntry>, val manual: Map<String, Map<HourKind, Int>>)

    /** Таблица наша, но данные на скрытом листе не читаются. */
    class Broken(cause: Exception) : IOException(cause)

    /** [routes] — что записать, [months] — за какие месяцы итоги, [all] — все поездки программы: по ним видно,
     *  где поездка закончилась. Имена снимков не пишутся, самих снимков в файле нет. */
    fun write(out: OutputStream, routes: List<RouteEntry>, months: List<String>, all: List<RouteEntry>, manual: Map<String, Map<HourKind, Int>>, norms: EnergyNormTable) {
        val ordered = routes.sortedWith(WholeTrip.ORDER)
        val trips = months.sorted().map { month -> trips(month, ordered, norms) }
        val totals = months(months, all, manual, norms)
        // Месяцев бывает много, тогда итоги впереди, чтобы их не искать.
        val sheets = (if (trips.size > 1) listOf(totals) + trips else trips + totals) + listOf(stops(ordered), details(ordered), data(ordered, manual.filterKeys { it in months }))
        val shared = linkedMapOf<String, Int>()
        ZipOutputStream(out).use { zip ->
            fun part(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$text".toByteArray())
                zip.closeEntry()
            }
            part("[Content_Types].xml", "<Types xmlns=\"$PACKAGE/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"$TYPE.sheet.main+xml\"/>" +
                sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"$TYPE.worksheet+xml\"/>" } +
                "<Override PartName=\"/xl/styles.xml\" ContentType=\"$TYPE.styles+xml\"/><Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"$TYPE.sharedStrings+xml\"/></Types>")
            part("_rels/.rels", "<Relationships xmlns=\"$PACKAGE/relationships\"><Relationship Id=\"rId1\" Type=\"$OFFICE/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            part("xl/workbook.xml", "<workbook xmlns=\"$MAIN\" xmlns:r=\"$OFFICE/relationships\"><sheets>" +
                sheets.mapIndexed { i, s -> "<sheet name=\"${s.name}\" sheetId=\"${i + 1}\"${if (s.name == DATA_SHEET) " state=\"veryHidden\"" else ""} r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets><definedNames>" +
                sheets.withIndex().filter { it.value.name != DATA_SHEET }.joinToString("") { (i, s) -> "<definedName name=\"_xlnm.Print_Titles\" localSheetId=\"$i\">'${s.name}'!\$1:\$1</definedName>" } + "</definedNames></workbook>")
            part("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"$PACKAGE/relationships\">" +
                sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$OFFICE/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } +
                "<Relationship Id=\"rIdStyles\" Type=\"$OFFICE/relationships/styles\" Target=\"styles.xml\"/><Relationship Id=\"rIdStrings\" Type=\"$OFFICE/relationships/sharedStrings\" Target=\"sharedStrings.xml\"/></Relationships>")
            sheets.forEachIndexed { i, sheet -> part("xl/worksheets/sheet${i + 1}.xml", xml(sheet, shared)) }
            part("xl/styles.xml", STYLES)
            part("xl/sharedStrings.xml", "<sst xmlns=\"$MAIN\">" + shared.keys.joinToString("") { "<si><t xml:space=\"preserve\">${XlsxTemplate.escape(it)}</t></si>" } + "</sst>")
        }
    }

    /** null — это не такой файл. */
    fun read(file: File): Copy? {
        val template = XlsxTemplate(file)
        if (DATA_SHEET !in template.sheets) return null
        val cells = template.read(listOf(DATA_SHEET)).getValue(DATA_SHEET)
        val packed = generateSequence(2) { it + 1 }.map { (cells["A$it"] as? CellValue.Text)?.value }.takeWhile { it != null }.joinToString("")
        val json = try {
            JSONObject(GZIPInputStream(Base64.getDecoder().decode(packed).inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw Broken(e)
        }
        val routes = json.getJSONArray("routes").let { array -> List(array.length()) { withoutFiles(RoutesStore.fromJson(array.getJSONObject(it))) } }
        val hours = json.getJSONObject("hours")
        return Copy(routes, hours.keys().asSequence().associateWith { month ->
            val values = hours.getJSONObject(month)
            HourKind.values().filter { values.has(it.name) }.associateWith { values.getInt(it.name) }
        })
    }

    private fun withDocuments(e: RouteEntry, change: (IssuedDocument) -> IssuedDocument) = e.copy(
        brakeCertificates = e.brakeCertificates.map(change), warningForms = e.warningForms.map(change), reports = e.reports.map(change), otherDocuments = e.otherDocuments.map(change)
    )

    fun withoutFiles(e: RouteEntry): RouteEntry = withDocuments(e) { it.copy(files = emptyList()) }

    /** Поездка, какой она вернётся из файла: при чтении пустые счётчики добавляются до трёх. */
    internal fun asInFile(e: RouteEntry): RouteEntry = RoutesStore.fromJson(RoutesStore.toJson(withoutFiles(e)))

    /** Поездка из файла вместо [old]. Снимков в файле нет, поэтому прежние остаются: у тех же документов, а если
     *  такого документа в файле нет — вместе с ним. */
    fun replacing(new: RouteEntry, old: RouteEntry): RouteEntry {
        fun merge(new: List<IssuedDocument>, old: List<IssuedDocument>): List<IssuedDocument> {
            val left = old.filter { it.files.isNotEmpty() }.toMutableList()
            fun take(same: (IssuedDocument) -> Boolean) = left.firstOrNull(same)?.also { left.remove(it) }?.files.orEmpty()
            return new.map { d -> d.copy(files = take { it.dateMillis == d.dateMillis && it.time == d.time && it.station == d.station && it.text == d.text }) } + left
        }
        return new.copy(
            id = old.id, brakeCertificates = merge(new.brakeCertificates, old.brakeCertificates), warningForms = merge(new.warningForms, old.warningForms),
            reports = merge(new.reports, old.reports), otherDocuments = merge(new.otherDocuments, old.otherDocuments)
        )
    }

    /** Чего из файла в программе нет, что записано иначе и сколько совпадает. */
    class Comparison(val added: List<RouteEntry>, val changed: List<RouteEntry>, val same: Int)

    fun compare(copy: List<RouteEntry>, stored: List<RouteEntry>): Comparison {
        val byId = stored.associateBy { it.id }
        val ids = copy.map { it.id }.toSet()
        // Ту же поездку могли раньше загрузить из другой таблицы, под другим номером.
        val byKey = RouteWorkbookReader.byKey(stored.filter { it.id !in ids })
        val added = mutableListOf<RouteEntry>()
        val changed = mutableListOf<RouteEntry>()
        var same = 0
        val unknown = copy.distinctBy { it.id }.filter { it.id !in byId }
        val pairs = copy.distinctBy { it.id }.mapNotNull { new -> byId[new.id]?.let { new to it } } + RouteWorkbookReader.byKey(unknown).map { (key, new) -> new to byKey[key] }
        for ((new, old) in pairs) when {
            old == null -> added.add(new)
            asInFile(old).copy(id = new.id) == new -> same++
            else -> changed.add(replacing(new, old))
        }
        return Comparison(added, changed, same)
    }

    private enum class Look(val style: Int) { TEXT(0), HEAD(1), DATE(2), TIME(3), HOURS(4), NUMBER(0), ENERGY(5), LONG(6) }

    private class Cell(val value: CellValue, val look: Look)

    private class Sheet(val name: String, val widths: List<Int>, val rows: List<List<Cell?>>)

    private class Column<T>(val title: String, val width: Int, val cell: (T) -> Cell?)

    private fun <T> sheet(name: String, items: List<T>, columns: List<Column<T>>) =
        Sheet(name, columns.map { it.width }, listOf(columns.map { Cell(CellValue.Text(it.title), Look.HEAD) }) + items.map { item -> columns.map { it.cell(item) } })

    private fun text(value: String, look: Look = Look.TEXT) = value.trim().takeIf { it.isNotEmpty() }?.let { Cell(CellValue.Text(it), look) }

    /** Число — числом, чтобы его можно было складывать; "0123" и длинные номера остаются текстом. */
    private fun number(value: String) = if (NUMBER.matches(value)) Cell(CellValue.Number(value.toDouble()), Look.NUMBER) else text(value)

    private fun date(millis: Long) = Cell(CellValue.Number(Math.floorDiv(MoscowTime.wallClock(millis), 86_400_000L) + 25_569.0), Look.DATE)

    private fun time(value: String) = WorkTime.toMinutes(value)?.let { Cell(CellValue.Number(it / 1440.0), Look.TIME) } ?: text(value)

    private fun hours(minutes: Int?) = minutes?.let { Cell(CellValue.Number(it / 1440.0), Look.HOURS) }

    private fun energy(value: Double?) = value?.let { Cell(CellValue.Number(round(it * 100) / 100), Look.ENERGY) }

    private fun place(e: RouteEntry, from: Boolean): String {
        val own = if (from) e.fromStation else e.toStation
        val rideOnly = e.fromStation.isBlank() && e.toStation.isBlank()
        return LineStations.label(if (rideOnly) (if (from) e.passengerTrips.firstOrNull()?.from else e.passengerTrips.lastOrNull()?.to).orEmpty() else own)
    }

    private fun nameOf(month: String) = "${MonthSplit.title(month)} ${month.take(4)}"

    /** Переходная поездка стоит на листах обоих месяцев, на каждом — своя часть, как в самой программе. Поэтому
     *  строки листа складываются в итог месяца. */
    private fun trips(month: String, all: List<RouteEntry>, norms: EnergyNormTable): Sheet {
        val whole = all.filter { MonthSplit.part(it, month) != null }.associateBy { MonthSplit.piece(it, month) }
        val energy = whole.mapValues { (_, route) -> if (MonthSplit.mainMonth(route) == month) EnergyNorm.calculate(route, norms) else null }
        fun part(piece: RouteEntry) = MonthSplit.part(whole.getValue(piece), month)
        return sheet(nameOf(month), whole.keys.toList(), listOf(
            Column("Дата", 11) { date(it.dateMillis) },
            Column("Откуда", 15) { text(place(it, true)) },
            Column("Куда", 15) { text(place(it, false)) },
            Column("Явка", 7) { time(it.yavka.ifBlank { it.passengerTrips.firstOrNull()?.yavka.orEmpty() }) },
            Column("Сдача", 7) { time(it.sdachaFinal.ifBlank { it.passengerTrips.lastOrNull()?.sdacha.orEmpty() }) },
            Column("С поездом", 10) { hours(part(it)?.work) },
            Column("Пассажиром", 12) { hours(part(it)?.passenger) },
            Column("Всего часов", 9) { hours(part(it)?.total) },
            Column("Ночные", 9) { e -> hours(part(e)?.let { it.night.takeIf { _ -> it.total != null } }) },
            Column("№ поезда", 9) { number(it.trainNumber) },
            Column("Электровоз", 12) { text(it.locoSeries) },
            Column("№ электровоза", 13) { number(it.locoNumber) },
            Column("Брутто, т", 9) { number(it.bruttoT) },
            Column("Нетто, т", 9) { number(it.nettoT) },
            Column("Осей", 7) { number(it.axles) },
            Column("Усл. длина", 8) { number(it.condLength) },
            Column("Тяга", 10) { energy(energy.getValue(it)?.traction) },
            Column("Рекуперация", 12) { e -> energy.getValue(e)?.let { energy(it.regen.takeIf { _ -> it.traction != null }) } },
            Column("Расход", 10) { energy(energy.getValue(it)?.fact) },
            Column("Норма", 10) { energy(energy.getValue(it)?.norm) },
            Column("Экономия", 10) { energy(energy.getValue(it)?.saving) },
            Column("Помощник", 24) { text(it.assistantDriver) }
        ))
    }

    private fun months(months: List<String>, all: List<RouteEntry>, manual: Map<String, Map<HourKind, Int>>, norms: EnergyNormTable): Sheet {
        val hours = months.associateWith { month -> MonthHours(month, all.filter { MonthSplit.part(it, month) != null }, manual[month].orEmpty()) }
        val energy = all.filter { route -> MonthSplit.mainMonth(route) in hours }.groupBy({ MonthSplit.mainMonth(it) }, { EnergyNorm.calculate(it, norms) })
        val trips = WholeTrip.split(all).filter { it.finished }.groupingBy { it.endMonth }.eachCount()
        fun sum(month: String, value: (EnergyResult) -> Double?) = energy[month].orEmpty().mapNotNull(value).takeIf { it.isNotEmpty() }?.sum()
        return sheet("По месяцам", months.sorted(), listOf(
            Column("Месяц", 17) { text(nameOf(it)) },
            Column("Поездок", 9) { number("${trips[it] ?: 0}") },
            Column("Направлений", 13) { number("${hours.getValue(it).routes.size}") },
            Column("С поездом", 11) { hours(hours.getValue(it).work) },
            Column("Пассажиром", 12) { hours(hours.getValue(it).passenger) },
            Column("Всего часов", 9) { hours(hours.getValue(it).total) },
            Column("Ночные", 9) { hours(hours.getValue(it).night) },
            Column("Норма часов", 9) { hours(hours.getValue(it).individualNorm) },
            Column("Расход электроэнергии", 16) { month -> energy(sum(month) { it.fact }) },
            Column("Экономия", 11) { month -> energy(sum(month) { it.saving }) }
        ))
    }

    private fun stops(routes: List<RouteEntry>) = sheet("Остановки", routes.flatMap { e -> e.stops.map { e to it } }, listOf<Column<Pair<RouteEntry, Stop>>>(
        Column("Дата", 11) { date(it.first.dateMillis) },
        Column("№ поезда", 9) { number(it.first.trainNumber) },
        Column("Станция или километр", 24) { text(LineStations.label(it.second.place)) },
        Column("Прибытие", 10) { time(it.second.arrival) },
        Column("Отправление", 13) { time(it.second.departure) },
        Column("Стоянка", 9) { hours(it.second.idleMinutes()) },
        Column("Вне маршрута: прибытие", 14) { time(it.second.offRouteArrival) },
        Column("Вне маршрута: отправление", 14) { time(it.second.offRouteDeparture) },
        Column("Боковой путь", 10) { text(if (it.second.sideTrack) "да" else "") },
        Column("Предупреждение", 20) { text(it.second.warning, Look.LONG) },
        Column("Примечание и комментарий", 45) { text(listOf(it.second.note, it.second.comment).filter { s -> s.isNotBlank() }.joinToString("; "), Look.LONG) }
    ))

    private class Detail(val route: RouteEntry, val title: String, val value: String)

    private fun details(routes: List<RouteEntry>) = sheet("Подробно", routes.flatMap { details(it) }, listOf(
        Column("Дата", 11) { date(it.route.dateMillis) },
        Column("№ поезда", 9) { number(it.route.trainNumber) },
        Column("Что", 30) { text(it.title) },
        Column("Записано", 90) { text(it.value, Look.LONG) }
    ))

    /** Всё, чего нет на других листах. */
    private fun details(e: RouteEntry): List<Detail> {
        val list = mutableListOf<Detail>()
        fun add(title: String, vararg parts: String?) {
            val value = parts.filter { !it.isNullOrBlank() }.joinToString(", ")
            if (value.isNotEmpty()) list.add(Detail(e, title, value))
        }
        fun named(name: String, value: String) = if (value.isBlank()) null else "$name $value"
        fun span(from: String, to: String) = if (from.isBlank() && to.isBlank()) null else "$from – $to"
        fun way(from: String, to: String) = span(LineStations.label(from), LineStations.label(to))
        fun train(number: String, netto: String, brutto: String, axles: String, length: String = "") =
            listOfNotNull(named("поезд №", number), named("нетто", netto), named("брутто", brutto), named("осей", axles), named("усл. длина", length)).joinToString(", ")
        fun shoes(rows: List<BrakeShoeRow>) = rows.filter { it.axles.isNotBlank() }.joinToString("; ") { listOfNotNull(it.label.ifBlank { null }, named("по", it.coefficient), named("осей", it.axles)).joinToString(", ") }
        fun density(two: String, four: String) = named("плотность", listOfNotNull(named("во II", two), named("в IV", four)).joinToString(", "))

        add("№ маршрута", e.routeNumber)
        // На листах месяцев у неё только свои части, а здесь явка и сдача целиком.
        MonthSplit.label(e)?.let { add("Переходная поездка", named("явка", e.yavka), named("сдача", e.sdachaFinal), it) }
        add("Приёмка", span(e.priemkaStart, e.priemkaEnd))
        add("Сдача предыдущей бригады", e.sdachaPrevCrew)
        add("Выход на КП", e.kpVyhod)
        add("Заход на КП", e.kpZahod)
        add("Сдача локомотива", span(e.sdachaStart, e.sdachaEnd))
        add("Приписка электровоза", e.depotAssignment)
        add("Температура", e.temperatureC)
        add("Приборы безопасности", e.safetyDeviceType, named("№", e.safetyDeviceNumber), named("кассета", e.cassetteNumber), named("УСАВП", e.usavpNumber), named("карта", e.cardNumber))
        add("Помощник, табельный №", e.assistantBadge)
        add("Сдал", e.handoverRole, e.handoverName)
        add("Принял", e.receiverRole, e.receiverName)
        add("Справка ВУ-45 передана", "да".takeIf { e.certificatePassed })
        add("Ветка", e.branch)
        fun meters(name: String, meters: List<EnergyMeter>, ok: Boolean) = meters.forEachIndexed { i, m ->
            if (m != EnergyMeter()) add("$name, счётчик ${i + 1}", named("принял", m.prinyato), named("сдал", m.sdano), "неисправен".takeIf { !ok })
        }
        meters("Тяга", e.tractionMeters, e.tractionMetersOk)
        meters("Рекуперация", e.regenMeters, e.regenMetersOk)
        for (t in e.passengerTrips) add("Следование пассажиром", way(t.from, t.to), named("маршрут №", t.routeNumber), named("явка", t.yavka), named("сдача", t.sdacha), t.vehicle, named("№", t.trainNumber),
            named("отправление", t.departure), named("прибытие", t.arrival))
        for (r in e.speedRestrictions) add("Ограничение скорости", LineStations.label(r.place), named("скорость", r.speed))
        for (c in e.trainChanges) add("Изменение состава", LineStations.label(c.place), train(c.trainNumber, c.nettoT, c.bruttoT, c.axles, c.condLength), shoes(c.brakeShoeRows.orEmpty()), density(c.densityFact2, c.densityFact4))
        for (b in e.brakeTests) add("Проба тормозов", named("километр", b.km), named("пикет", b.pk), named("скорость", b.speed))
        for (o in e.orders) add("Приказ", named("№", o.number), o.subject, named("кто дал:", o.confirmers.joinToString(", ")))
        add("Примечания", e.notes)
        for (l in e.tractionLegs) add(l.kind, way(l.from, l.to), l.locomotives.joinToString(", ") { "${it.series} ${it.number}".trim() })
        for (m in e.maneuvers) add("Манёвры", m.station, span(m.start, m.end), m.moves.filter { !it.isBlank() }.joinToString("; ") { "${it.from} ${it.kind} ${it.to}".trim() })
        add("Справка ВУ-45", shoes(e.brakeShoeRows), density(e.densityFact2, e.densityFact4))
        for (c in e.extraCertificates) add("Ещё справка ВУ-45", train(c.trainNumber, c.nettoT, c.bruttoT, c.axles), shoes(c.brakeShoeRows), density(c.densityFact2, c.densityFact4))
        add("Автоведение, %", e.autopilotPercent)
        for (a in e.autopilotTrips) add("Автоведение", named("всего км", a.totalKm), named("в автоведении", a.autopilotKm))
        val day = MoscowTime.format("dd.MM.yyyy")
        for ((name, documents) in listOf("ВУ-45 в расшифровку" to e.brakeCertificates, "ДУ-61 в расшифровку" to e.warningForms, "Рапорт в расшифровку" to e.reports, "Документ в расшифровку" to e.otherDocuments))
            for (d in documents) add(name, day.format(d.dateMillis), d.time, d.station, train(d.trainNumber, "", d.weight, d.axles), d.text)
        add("Документы, примечание", e.dokDecoding)
        return list
    }

    private fun data(routes: List<RouteEntry>, manual: Map<String, Map<HourKind, Int>>): Sheet {
        val json = JSONObject()
            .put("routes", JSONArray().apply { routes.forEach { put(RoutesStore.toJson(withoutFiles(it))) } })
            .put("hours", JSONObject().apply { manual.forEach { (month, hours) -> put(month, JSONObject().apply { hours.forEach { (kind, minutes) -> put(kind.name, minutes) } }) } })
        val packed = ByteArrayOutputStream().also { bytes -> GZIPOutputStream(bytes).use { it.write(json.toString().toByteArray()) } }.toByteArray()
        return Sheet(DATA_SHEET, listOf(60), (listOf(DATA_MARK) + Base64.getEncoder().encodeToString(packed).chunked(CHUNK)).map { listOf(Cell(CellValue.Text(it), Look.TEXT)) })
    }

    private fun column(index: Int): String = if (index < 26) "${'A' + index}" else column(index / 26 - 1) + ('A' + index % 26)

    private fun xml(sheet: Sheet, shared: MutableMap<String, Int>): String {
        val last = column(sheet.widths.lastIndex)
        val isData = sheet.name == DATA_SHEET
        val rows = sheet.rows.withIndex().joinToString("") { (i, row) ->
            "<row r=\"${i + 1}\">" + row.withIndex().joinToString("") { (c, cell) ->
                val at = "r=\"${column(c)}${i + 1}\""
                when (val value = cell?.value) {
                    is CellValue.Number -> "<c $at s=\"${cell.look.style}\"><v>${value.value.toBigDecimal().stripTrailingZeros().toPlainString()}</v></c>"
                    is CellValue.Text -> "<c $at s=\"${cell.look.style}\" t=\"s\"><v>${shared.getOrPut(value.value) { shared.size }}</v></c>"
                    else -> ""
                }
            } + "</row>"
        }
        return "<worksheet xmlns=\"$MAIN\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>" +
            (if (isData) "" else "<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>") +
            "<cols>" + sheet.widths.withIndex().joinToString("") { (i, width) -> "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$width\" customWidth=\"1\"/>" } + "</cols><sheetData>$rows</sheetData>" +
            (if (isData) "" else "<autoFilter ref=\"A1:$last${sheet.rows.size}\"/>") +
            "<pageMargins left=\"0.4\" right=\"0.4\" top=\"0.4\" bottom=\"0.4\" header=\"0.2\" footer=\"0.2\"/><pageSetup paperSize=\"9\" orientation=\"landscape\" fitToHeight=\"0\"/></worksheet>"
    }

    private val NUMBER = Regex("0|[1-9]\\d{0,9}")
    private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006"
    private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
    private const val TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    private const val TOP = "<alignment vertical=\"top\""
    /** Номера оформлений — в [Look]. */
    private const val STYLES = "<styleSheet xmlns=\"$MAIN\"><numFmts count=\"2\"><numFmt numFmtId=\"164\" formatCode=\"dd.mm.yyyy\"/><numFmt numFmtId=\"165\" formatCode=\"[h]:mm\"/></numFmts>" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFD9E2F3\"/></patternFill></fill></fills>" +
        "<borders count=\"2\"><border/><border><left style=\"thin\"><color rgb=\"FFBFBFBF\"/></left><right style=\"thin\"><color rgb=\"FFBFBFBF\"/></right><top style=\"thin\"><color rgb=\"FFBFBFBF\"/></top><bottom style=\"thin\"><color rgb=\"FFBFBFBF\"/></bottom></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"7\">" +
        "<xf applyAlignment=\"1\">$TOP horizontal=\"left\"/></xf>" +
        "<xf fontId=\"1\" fillId=\"2\" borderId=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>" +
        "<xf numFmtId=\"164\" applyNumberFormat=\"1\" applyAlignment=\"1\">$TOP horizontal=\"left\"/></xf>" +
        "<xf numFmtId=\"20\" applyNumberFormat=\"1\" applyAlignment=\"1\">$TOP horizontal=\"center\"/></xf>" +
        "<xf numFmtId=\"165\" applyNumberFormat=\"1\" applyAlignment=\"1\">$TOP horizontal=\"center\"/></xf>" +
        "<xf numFmtId=\"2\" applyNumberFormat=\"1\" applyAlignment=\"1\">$TOP horizontal=\"right\"/></xf>" +
        "<xf applyAlignment=\"1\">$TOP wrapText=\"1\"/></xf></cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
}
