package ru.traindriver.routes.route

import java.io.File

/** Обратное к [RouteWorkbook]: поездки из заполненной таблицы машиниста, один лист — одна поездка. */
object RouteWorkbookReader {

    /** [skipped] — листы, где что-то вписано, но нет даты: такую поездку некуда положить.
     *  [otherLayout] — ячейки, где стоят не те подписи: таблица другого образца, поездки из неё
     *  не читаются, иначе данные попали бы не в свои поля. [unread] — отдельные такие листы. */
    class Result(val routes: List<RouteEntry>, val skipped: List<String>, val otherLayout: List<String> = emptyList(), val unread: List<String> = emptyList(),
        /** Вписанные вручную часы (отвлечения, выходные…) по месяцам. */
        val manual: Map<String, Map<HourKind, Int>> = emptyMap())

    /** По каким подписям узнаётся расположение ячеек. */
    internal val LABELS = mapOf(
        "A2" to "Дата", "A3" to "Явка", "A10" to "Направление", "A12" to "Кассета/УСАВП", "D1" to "Серия эл-за", "D4" to "№ поезда",
        "D5" to "Вес Н/Б", "D6" to "Кол-во осей", "G11" to "От", "F15" to "Приказы и примечания", "O17" to "во II факт.", "AA17" to "Дата",
        "AA19" to "Станция", "G28" to "Примечания", "L28" to "Вне маршрута", "A29" to "станция или км", "B29" to "приб", "N29" to "№ поезда",
        "S33" to "станция или км", "U33" to "скорость"
    )

    private const val MANEUVER_MARK = "ман."
    /** Столбцы "Данные поезда при изменении в пути следования": № поезда, нетто, брутто, осей, усл. дл. */
    internal val TRAIN_CHANGES = listOf("N", "O", "P", "Q", "R")
    internal val SETTINGS = setOf("P8", "X31", "E16", "H25", "H27") + HourKind.values().mapNotNull { it.cell }
    private val ASSISTANT = Regex("^(.*?)\\s*таб\\.?\\s*№?\\s*(\\d+)$")
    private val WARM = Regex("^t=\\+(\\d+)°C$")

    /** null — это не маршрутный лист. [firstId] — номер первой поездки, у остальных следующие. */
    fun read(file: File, firstId: Long): Result? {
        val template = XlsxTemplate(file)
        if (RouteWorkbook.tripSheets(template) == 0) return readOld(template, firstId)
        val names = template.sheets.keys.filter { it.toIntOrNull() != null }.sortedBy { it.toInt() }
        val inputs = RouteWorkbook.blankCells().keys
        val otherLayout = otherLayout(template, names.first())
        if (otherLayout.isNotEmpty()) return Result(emptyList(), emptyList(), otherLayout)
        val routes = mutableListOf<RouteEntry>()
        val skipped = mutableListOf<String>()
        val manual = mutableMapOf<String, MutableMap<HourKind, Int>>()
        for ((name, cells) in template.read(names, inputs + SETTINGS)) {
            val date = date(cells["B2"])
            if (date != null) {
                val route = entry(cells, firstId + routes.size, date).also { routes.add(it) }
                for (kind in HourKind.values()) {
                    val minutes = ((cells[kind.cell] as? CellValue.Number)?.value ?: continue).let { Math.round(it * 24 * 60).toInt() }
                    if (minutes > 0) manual.getOrPut(MonthSplit.mainMonth(route)) { mutableMapOf() }.merge(kind, minutes, Int::plus)
                }
            } else if (cells.keys.any { it !in SETTINGS }) skipped.add(name)
        }
        return Result(routes, skipped, manual = manual)
    }

    internal fun otherLayout(template: XlsxTemplate, sheet: String): List<String> {
        val labels = template.read(listOf(sheet), LABELS.keys).values.first()
        return LABELS.filter { (cell, label) -> letters((labels[cell] as? CellValue.Text)?.value ?: "") != letters(label) }.keys.toList()
    }

    /** Таблицы прежних лет, см. [OldWorkbook]. */
    private fun readOld(template: XlsxTemplate, firstId: Long): Result? {
        val names = template.sheets.keys.filter { it.toIntOrNull() != null }.sortedBy { it.toInt() }
        val sheets = template.read(names).mapValues { OldWorkbook(it.value) }.filterValues { !it.isOther }
        if (sheets.isEmpty()) return null
        val broken = sheets.filterValues { it.missing.isNotEmpty() }
        if (broken.size == sheets.size) return Result(emptyList(), emptyList(), broken.values.first().missing.map { "«$it»" })
        val routes = mutableListOf<RouteEntry>()
        val skipped = mutableListOf<String>()
        for ((name, sheet) in sheets - broken.keys) {
            val date = date(sheet.date)
            if (date != null) routes.add(sheet.entry(firstId + routes.size, date)) else if (!sheet.isEmpty) skipped.add(name)
        }
        return Result(routes, skipped, unread = broken.map { (name, sheet) -> "$name (нет ${sheet.missing.joinToString(", ") { "«$it»" }})" })
    }

    internal fun letters(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    /** По чему узнаётся одна и та же поездка: дата и явка. Одинаковые внутри одного списка
     *  (две поездки за день без явки) различаются порядковым номером. */
    fun byKey(routes: List<RouteEntry>): Map<String, RouteEntry> {
        val day = MoscowTime.format("yyyyMMdd")
        return routes.groupBy { "${day.format(it.dateMillis)} ${it.yavka}" }
            .flatMap { (key, same) -> same.mapIndexed { i, route -> "$key $i" to route } }.toMap()
    }

    internal fun entry(cells: Map<String, CellValue>, id: Long, date: Long): RouteEntry {
        fun text(cell: String): String = when (val value = cells[cell]) {
            is CellValue.Text -> value.value.trim()
            is CellValue.Number -> plain(value.value)
            else -> ""
        }
        fun time(cell: String): String = time(cells[cell])
        fun yes(cell: String): Boolean = !text(cell).equals("нет", ignoreCase = true)
        fun meters(rows: IntRange) = RoutesStore.trimMeters(rows.map { EnergyMeter(text("B$it"), text("C$it")) })

        val from = text("B10")
        val to = text("C10")
        val byStations = listOf(from, to).any { it.isNotEmpty() && it.toIntOrNull() == null } || (from + to).isEmpty()
        val assistant = ASSISTANT.find(text("B14"))
        val notes = mutableListOf<String>()
        val orders = mutableListOf<OrderItem>()
        var temperature = text("F14").let { if (it.toIntOrNull() ?: 0 > 0) "-$it" else it }
        for (row in RouteWorkbook.ORDERS) {
            val who = text("I$row")
            val warm = WARM.find(who)
            when {
                text("F$row").isNotEmpty() || text("G$row").isNotEmpty() -> orders.add(OrderItem(text("F$row"), text("G$row"), listOf(who).filter { it.isNotEmpty() }))
                warm != null -> temperature = warm.groupValues[1]
                who.isNotEmpty() -> notes.add(who)
            }
        }
        fun documents(vararg columns: String) = columns.mapNotNull { c ->
            IssuedDocument(date(cells["${c}17"]) ?: date, time("${c}18"), text("${c}19"))
                .takeIf { it.time.isNotEmpty() || it.station.isNotEmpty() || text("${c}17").isNotEmpty() }
        }
        val passengers = listOf("H" to "I8", "J" to "L8").mapNotNull { (c, arrivalStation) ->
            val train = text("${c}5")
            val car = train.startsWith(RouteWorkbook.CAR, ignoreCase = true) || train.startsWith("авто", ignoreCase = true)
            PassengerTrip(
                text("${c}2"), time("${c}3"), time("${c}4"), if (car) RouteEntry.VEHICLE_CAR else RouteEntry.VEHICLE_TRAIN,
                if (car) "" else train, time("${c}6"), time("${c}7"), text("${c}8"), text(arrivalStation)
            ).takeIf { it != PassengerTrip() }
        }
        val legs = (12..14).mapNotNull { row ->
            val locomotives = listOf("J" to "L", "M" to "N", "O" to "P", "Q" to "R")
                .map { (series, number) -> TractionLocomotive(text("$series$row"), text("$number$row")) }.filter { it != TractionLocomotive() }
            val kind = text("I$row")
            if (kind.isEmpty() && locomotives.isEmpty() && text("G$row").isEmpty() && text("H$row").isEmpty()) return@mapNotNull null
            TractionLeg(if (kind == RouteWorkbook.SECOND_TRACTION) TractionLeg.KIND_DOUBLE else kind.ifEmpty { TractionLeg.KIND_SPLOTKA }, text("G$row"), text("H$row"), locomotives)
        }
        val brakes = RouteWorkbook.BRAKES.mapIndexedNotNull { i, row ->
            val axles = text("T$row")
            if (row < RouteWorkbook.OWN_BRAKES_FROM) BrakeShoeCategories.DEFAULT[i].copy(axles = axles)
            else BrakeShoeRow("", text("S$row"), axles).takeIf { it != BrakeShoeRow() }
        }

        val stops = mutableListOf<Stop>()
        val changes = mutableListOf<TrainChange>()
        val original = listOf("E4", "E5", "F5", "E6", "E7").map { text(it) }
        val maneuvers = mutableListOf<Maneuver>()
        var maneuverOpen = false
        for (row in RouteWorkbook.STOPS) {
            val note = text("G$row")
            val (ownNote, warning) = (note.split(RouteWorkbook.WARNING_MARK, limit = 2) + "").let { it[0].trim() to it[1].trim() }
            val stop = Stop(
                text("A$row"), time("B$row"), time("C$row"), warning,
                sideTrack = text("K$row").equals("да", ignoreCase = true), note = ownNote,
                offRouteArrival = time("L$row"), offRouteDeparture = time("M$row"),
                printOffRoute = text("${StripRepair.MARK_COLUMN}$row").equals("да", ignoreCase = true)
            )
            val train = TRAIN_CHANGES.map { column -> text("$column$row").takeIf { it != RouteWorkbook.NO_NUMBER } ?: "" }
            // В первой строке стоит состав, с которым поехали.
            if (train.any { it.isNotEmpty() } && !(row == RouteWorkbook.STOPS.first && train == original))
                changes.add(TrainChange(stop.place, train[0], train[1], train[2], train[3], train[4]))
            if (note.startsWith(MANEUVER_MARK, ignoreCase = true)) {
                val maneuver = Maneuver(stop.arrival, stop.departure, stop.place, moves(note.drop(MANEUVER_MARK.length)))
                val last = maneuvers.lastOrNull()
                // Строки подряд на одной станции — одна маневровая работа.
                if (maneuverOpen && last != null && last.station == maneuver.station) maneuvers[maneuvers.lastIndex] = last.copy(moves = last.moves + maneuver.moves)
                else maneuvers.add(maneuver)
                maneuverOpen = true
            } else if (stop != Stop()) {
                stops.add(stop)
                maneuverOpen = false
            }
        }
        // Время манёвров в таблице стоит отдельно, в том же порядке.
        (25..27).map { time("L$it") to time("M$it") }.filter { it != "" to "" }.forEachIndexed { i, (start, end) ->
            if (i < maneuvers.size) maneuvers[i] = maneuvers[i].copy(start = start, end = end) else maneuvers.add(Maneuver(start, end))
        }

        val entry = RouteEntry(
            id = id, dateMillis = date, routeNumber = text("B1"), yavka = time("B3"),
            priemkaStart = time("B4"), priemkaEnd = time("C4"), sdachaPrevCrew = time("B5"),
            kpVyhod = time("B6"), kpZahod = time("B7"), sdachaStart = time("B8"), sdachaEnd = time("C8"), sdachaFinal = time("B9"),
            byStations = byStations,
            fromStation = if (byStations) from else "", toStation = if (byStations) to else "",
            fromKm = if (byStations) "" else from, toKm = if (byStations) "" else to, branch = text("E11"),
            safetyDeviceType = text("B11"), safetyDeviceNumber = text("C11"), cassetteNumber = text("B12"), usavpNumber = text("C12"), cardNumber = text("C13"),
            assistantDriver = assistant?.groupValues?.get(1) ?: text("B14"), assistantBadge = assistant?.groupValues?.get(2) ?: "",
            locoSeries = text("E1"), locoNumber = text("E2"), depotAssignment = text("E3"), trainNumber = text("E4"),
            nettoT = text("E5"), bruttoT = text("F5"), axles = text("E6"), condLength = text("E7"), temperatureC = temperature,
            handoverRole = text("E12"), handoverName = text("F12"), receiverRole = text("E13"), receiverName = text("F13"),
            certificatePassed = text("X31").equals("Передал", ignoreCase = true),
            tractionMeters = meters(16..19), regenMeters = meters(21..24), metersInHundredths = yes("E16"),
            tractionMetersOk = yes("H25"), regenMetersOk = yes("H27"),
            passengerTrips = passengers, tractionLegs = legs, orders = orders, notes = notes.joinToString("\n"),
            autopilotTrips = listOf("X", "Y", "Z", "AA", "AB").map { AutopilotTrip(text("${it}11"), text("${it}12")) }.filter { it.totalKm.isNotEmpty() },
            brakeShoeRows = brakes, densityFact2 = text("P17"), densityFact4 = text("P18"),
            brakeTests = listOf("Y", "AA", "AC").map { BrakeTest(text("${it}34"), text("${it}35"), text("${it}36")) }.filter { it != BrakeTest() },
            brakeCertificates = documents("AB", "AD"), warningForms = documents("AC", "AE"),
            speedRestrictions = RouteWorkbook.RESTRICTIONS.map { SpeedRestriction(text("S$it"), text("U$it")) }.filter { it != SpeedRestriction() },
            stops = stops, maneuvers = maneuvers, trainChanges = changes
        )
        // Половина переходной поездки в первом месяце не окончена, где бы ни была станция прибытия.
        val atHome = mapOf("да" to true, "нет" to false)[text("P8").lowercase()]
        return if (atHome == null || atHome == RouteWorkbook.arrivesHome(entry) || MonthSplit.isMarked(entry)) entry else entry.copy(atHome = atHome)
    }

    /** "114 путь-М146 → до М2" — полурейсы 114 путь → М146 и М146 → М2. */
    private fun moves(text: String): List<ManeuverMove> {
        val points = text.split(Regex("[-–→]")).map { it.trim() }.filter { it.isNotEmpty() }
        if (points.size < 2) return points.map { ManeuverMove(it) }
        return points.zipWithNext { from, to ->
            val before = to.startsWith("до ")
            ManeuverMove(from.removePrefix("до "), if (before) "до" else if ("путь" in to) "на" else "за", to.removePrefix("до "))
        }
    }

    internal fun plain(value: Double): String =
        if (value == Math.rint(value)) value.toLong().toString() else (Math.round(value * 10_000) / 10_000.0).toString()

    private fun time(value: CellValue?): String {
        val minutes = when (value) {
            is CellValue.Number -> Math.round((value.value - Math.floor(value.value)) * 24 * 60).toInt() % (24 * 60)
            is CellValue.Text -> WorkTime.between("00:00", value.value.trim()) ?: return ""
            else -> return ""
        }
        return "%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)
    }

    /** Полдень этого дня по Москве; дата бывает числом Excel или текстом "1.09.2026". */
    internal fun date(value: CellValue?): Long? {
        val text = when (value) {
            is CellValue.Number -> {
                if (value.value < 1) return null
                val utc = java.text.SimpleDateFormat("d.M.yyyy", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                utc.format((Math.floor(value.value).toLong() - 25_569) * 86_400_000L)
            }
            is CellValue.Text -> value.value.trim()
            else -> return null
        }
        val (day, month, year) = Regex("^(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})").find(text)?.destructured ?: return null
        return MoscowTime.withDate(NOON, year.toInt(), month.toInt() - 1, day.toInt())
    }

    /** Любой московский полдень: 01.01.2026 12:00. */
    private const val NOON = 1_767_258_000_000L
}
