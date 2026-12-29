package ru.traindriver.routes.route

import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/** Поездки месяца в таблице машиниста: одна поездка — один лист "1", "2", "3"… Программа
 *  заполняет только те ячейки, которые машинист заполнял руками, остальное считает таблица.
 *  Лишние пустые листы убираются: машинист и сам удаляет их в конце месяца. */
object RouteWorkbook {
    internal val STOPS = 30..67
    internal val ORDERS = 16..22
    internal val RESTRICTIONS = 34..113
    internal val BRAKES = 18..30
    /** Коэффициенты 3,5…14 уже стоят в таблице, ниже — пустые строки. */
    internal const val OWN_BRAKES_FROM = 25
    internal const val SECOND_TRACTION = "2-я тяга"
    internal const val CAR = "УАЗ"
    internal const val WARNING_MARK = "предупр.:"
    /** Свободное место под справкой ВУ-45: нажатие после изменений состава, столбцы W, X, Y. */
    private val CHANGE_FORCES = 25..29
    internal val CHANGE_FORCE_CELLS = CHANGE_FORCES.flatMap { row -> listOf("W$row", "X$row", "Y$row") }
    /** Ячейка с заголовком этого места: по нему видно, что изменения состава на лист вписала программа. */
    internal const val CHANGE_FORCE_TITLE = "W25"
    /** У поезда нет номера, а таблица видит изменение состава только по номеру. */
    internal const val NO_NUMBER = "—"
    internal val STAMP_CELLS = listOf(StampRepair.TRAIN, StampRepair.FORCE, StampRepair.BRAKE_CALC)
    const val HOME = "Чита 1"

    fun assistant(e: RouteEntry): String =
        e.assistantDriver + if (e.assistantDriver.isBlank() || e.assistantBadge.isBlank()) "" else "  таб. №${e.assistantBadge}"

    /** "Окончание поездки": этим маршрутом машинист вернулся домой. */
    fun endsAtHome(e: RouteEntry): Boolean = e.atHome ?: arrivesHome(e)

    /** То же по одной станции прибытия, поезда или следования пассажиром. */
    fun arrivesHome(e: RouteEntry): Boolean = e.toStation == HOME || e.passengerTrips.any { it.to == HOME }

    /** Сколько листов для поездок в таблице; 0 — это не маршрутный лист. */
    fun tripSheets(template: XlsxTemplate): Int =
        if (listOf("Итог", "Данные").all { it in template.sheets }) generateSequence(1) { it + 1 }.takeWhile { "$it" in template.sheets }.count() else 0

    /** [manual] — вписанные за месяц часы; в таблице они складываются по листам, поэтому целиком на первом.
     *  [unfinished] — id переходных поездок, которые закончатся уже в следующем месяце. [norms] — нормы этого
     *  месяца, если их надо вписать взамен тех, что в таблице. */
    fun write(templateFile: File, routes: List<RouteEntry>, out: OutputStream, unfinished: Set<Long> = emptySet(), manual: Map<HourKind, Int> = emptyMap(), norms: EnergyNormTable? = null) {
        val template = XlsxTemplate(templateFile)
        val count = tripSheets(template)
        require(routes.size <= count) { "В таблице $count листов, а маршрутов ${routes.size}" }
        val sorted = routes.sortedWith(compareBy({ MoscowTime.format("yyyyMMdd").format(it.dateMillis) }, { it.yavka.ifBlank { "99" } }, { it.id }))
        val used = sorted.size.coerceAtLeast(1)
        val changes = (1..used).associate { "$it" to sorted.getOrNull(it - 1).let { e -> cells(e, finished = e?.id !in unfinished) + if (it == 1) manualCells(manual) else emptyMap() } }
        val normCells = norms?.let { mapOf(NormSheet.NAME to NormSheet.changes(template, it)) }.orEmpty().filterValues { it.isNotEmpty() }
        val marks = sorted.withIndex().associate { (i, e) -> "${i + 1}" to mark(e, finished = e.id !in unfinished) }
        // Образцом могла стать прежняя выгрузка: её пометки к новым поездкам не относятся.
        val old = template.marks.keys.associateWith { "" }
        template.write(out, changes + normCells, recalculated = setOf("Итог"), removed = (used + 1..count).map { "$it" }.toSet(), marked = old.filterKeys { (it.toIntOrNull() ?: 0) <= used } + marks)
    }

    /** Пометка листа: какая поездка на нём и что программа в него записала. По ней видно, менялась ли
     *  поездка в программе с тех пор, даже если на листе правили в Excel. */
    internal fun mark(e: RouteEntry, finished: Boolean): String {
        fun plain(value: CellValue): String = when (value) {
            is CellValue.Number -> "${value.value}"
            is CellValue.Text -> value.value
            is CellValue.Formula -> value.value
            is CellValue.Styled -> plain(value.value)
            CellValue.Empty -> ""
        }
        val text = cells(e, finished).filterNot { (cell, value) -> (cell in CHANGE_FORCE_CELLS || cell in STAMP_CELLS || cell.startsWith(StripRepair.MARK_COLUMN) || cell.startsWith(CommentRepair.COLUMN)) && plain(value).isEmpty() }
            // Без галочки лист такой же, как до её появления: прежние листы от неё не считаются изменёнными.
            .filterNot { (cell, value) -> cell == StampRepair.MOUNTAIN_TITLE || cell == StampRepair.MOUNTAIN && plain(value) == yesNo(false) }
            .entries.joinToString("\n") { (cell, value) -> "$cell=${plain(value)}" }
        return "${e.id}:" + MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    internal fun manualCells(manual: Map<HourKind, Int>): Map<String, CellValue> =
        manual.filterKeys { it.cell != null }.map { (kind, minutes) -> kind.cell!! to CellValue.Number(minutes / DAY_MINUTES) }.toMap()

    private const val DAY_MINUTES = 24 * 60.0

    private fun documentNote(name: String, d: IssuedDocument): String =
        listOf(name, MoscowTime.format("dd.MM.yyyy").format(d.dateMillis), d.time, d.station, documentDetails(d)).filter { it.isNotBlank() }.joinToString(" ")

    /** То, для чего на листе нет ячеек. */
    private fun documentDetails(d: IssuedDocument): String = listOf(
        d.trainNumber.ifNotBlank { "поезд №$it" }, d.weight.ifNotBlank { "вес $it" }, d.axles.ifNotBlank { "осей $it" }, d.text.trim().replace('\n', ' ')
    ).filter { it.isNotBlank() }.joinToString(" ")

    private fun String.ifNotBlank(label: (String) -> String) = if (isBlank()) "" else label(this)

    /** Все ячейки для ввода на листе; у пустого листа ([e] == null) они очищаются. */
    fun cells(e: RouteEntry?, finished: Boolean = true): Map<String, CellValue> {
        val cells = blankCells()
        fun put(cell: String, value: CellValue) { cells[cell] = value }
        fun text(cell: String, value: String) = put(cell, textOrNumber(value))
        fun time(cell: String, value: String) = put(cell, timeValue(value))
        if (e == null) return cells

        text("B1", e.routeNumber)
        put("B2", CellValue.Number(excelDate(e.dateMillis)))
        time("B3", e.yavka)
        time("B4", e.priemkaStart); time("C4", e.priemkaEnd)
        time("B5", e.sdachaPrevCrew)
        time("B6", e.kpVyhod); time("B7", e.kpZahod)
        time("B8", e.sdachaStart); time("C8", e.sdachaEnd)
        time("B9", e.sdachaFinal)
        text("B10", e.fromStation)
        text("C10", e.toStation)
        text("B11", e.safetyDeviceType); text("C11", e.safetyDeviceNumber)
        text("B12", e.cassetteNumber); text("C12", e.usavpNumber)
        text("C13", e.cardNumber)
        text("B14", assistant(e))
        text("E1", e.locoSeries); text("E2", e.locoNumber); text("E3", e.depotAssignment)
        text("E4", e.trainNumber); text("E5", e.nettoT); text("F5", e.bruttoT)
        text("E6", e.axles); text("E7", e.condLength)
        text("E11", e.lineBranch() ?: "")
        text("E12", e.handoverRole); text("F12", e.handoverName)
        text("E13", e.receiverRole); text("F13", e.receiverName)

        // Чему в таблице не нашлось своей ячейки, то пишется в "Приказы и примечания".
        val notes = mutableListOf<String>()
        fun <T> fill(list: List<T>, places: Int, note: (T) -> String, write: (Int, T) -> Unit) {
            list.take(places).forEachIndexed(write)
            list.drop(places).mapTo(notes, note)
        }

        // Минус перед температурой таблица ставит сама.
        val degrees = e.temperatureC.toIntOrNull()
        if (degrees != null && degrees > 0) notes.add("t=+$degrees°C") else text("F14", degrees?.let { "${-it}" } ?: "")

        fun meters(list: List<EnergyMeter>, firstRow: Int, name: String) =
            fill(list.filter { it != EnergyMeter() }.let { filled -> if (list.size <= 4) list else filled }, 4,
                { "$name: принято ${it.prinyato}, сдано ${it.sdano}" }) { i, m ->
                text("B${firstRow + i}", m.prinyato); text("C${firstRow + i}", m.sdano)
            }
        meters(e.tractionMeters, 16, "тяга")
        meters(e.regenMeters, 21, "рекуперация")
        val decimal = CellValue.Text(yesNo(e.metersInHundredths))
        for (row in (16..19) + (21..24)) put("E$row", decimal)
        put("H25", CellValue.Text(yesNo(e.tractionMetersOk)))
        put("H27", CellValue.Text(yesNo(e.regenMetersOk)))
        put("P8", CellValue.Text(yesNo(finished && endsAtHome(e))))

        fill(e.passengerTrips, 2, { "пассажиром ${it.from} - ${it.to}, явка ${it.yavka}, сдача ${it.sdacha}" }) { i, trip ->
            val column = if (i == 0) "H" else "J"
            text("${column}2", trip.routeNumber)
            time("${column}3", trip.yavka); time("${column}4", trip.sdacha)
            text("${column}5", if (trip.vehicle == RouteEntry.VEHICLE_TRAIN) trip.trainNumber else CAR)
            time("${column}6", trip.departure); time("${column}7", trip.arrival)
            text("${column}8", trip.from); text(if (i == 0) "I8" else "L8", trip.to)
        }
        fill(e.tractionLegs, 3, { "${it.kind} ${it.from} - ${it.to}" }) { i, leg ->
            val row = 12 + i
            text("G$row", leg.from); text("H$row", leg.to); text("I$row", if (leg.kind == TractionLeg.KIND_DOUBLE) SECOND_TRACTION else leg.kind)
            fill(leg.locomotives, 4, { "${leg.kind}: ${it.series} №${it.number}" }) { j, loco ->
                text("${listOf("J", "M", "O", "Q")[j]}$row", loco.series)
                text("${listOf("L", "N", "P", "R")[j]}$row", loco.number)
            }
        }
        fill(e.autopilotTrips, 5, { "автоведение ${it.autopilotKm} из ${it.totalKm} км" }) { i, trip ->
            val column = listOf("X", "Y", "Z", "AA", "AB")[i]
            text("${column}11", trip.totalKm); text("${column}12", trip.autopilotKm.ifBlank { "0" })
        }
        if (e.autopilotTrips.isEmpty() && e.autopilotPercent.isNotBlank()) notes.add("автоведение ${e.autopilotPercent} %")

        text("P17", e.densityFact2); text("P18", e.densityFact4)
        fill(e.brakeShoeRows, BRAKES.last - BRAKES.first + 1, { "ось ${it.coefficient}: ${it.axles}" }) { i, brake ->
            val row = BRAKES.first + i
            if (row >= OWN_BRAKES_FROM) text("S$row", if (brake.axles.isBlank()) "" else brake.coefficient)
            text("T$row", brake.axles)
        }
        put(StampRepair.MOUNTAIN_TITLE, CellValue.Styled(CellValue.Text("Расчет ТБ на горный участок (да / нет)"), "L29"))
        put(StampRepair.MOUNTAIN, CellValue.Styled(CellValue.Text(yesNo(e.mountainBrakeCalc)), "G30"))
        put("X31", CellValue.Text(if (e.certificatePassed) "Передал" else "Нет"))
        val passed = e.passedCertificate()
        val force = passed.brakeShoeTotals().totalForce
        if (e.certificatePassed && (passed.trainNumber != e.trainNumber || force != e.brakeShoeTotals().totalForce)) {
            text(StampRepair.TRAIN, passed.trainNumber.ifBlank { NO_NUMBER })
            put(StampRepair.FORCE, CellValue.Number(Math.round(force * 100) / 100.0))
        }
        fill(e.brakeTests, 3, { "проба ${it.km} км ${it.pk} пк V=${it.speed}" }) { i, test ->
            val column = listOf("Y", "AA", "AC")[i]
            text("${column}34", test.km); text("${column}35", test.pk); text("${column}36", test.speed)
        }
        fun documents(list: List<IssuedDocument>, columns: List<String>, name: String) =
            fill(list, columns.size, { documentNote(name, it) }) { i, d ->
                put("${columns[i]}17", CellValue.Number(excelDate(d.dateMillis)))
                time("${columns[i]}18", d.time); text("${columns[i]}19", d.station)
                if (documentDetails(d).isNotEmpty()) notes.add(documentNote(name, d))
            }
        documents(e.brakeCertificates, listOf("AB", "AD"), "ВУ-45")
        documents(e.warningForms, listOf("AC", "AE"), "ДУ-61")
        documents(e.reports, emptyList(), "рапорт")
        documents(e.otherDocuments, emptyList(), "документ")

        fill(e.speedRestrictions, RESTRICTIONS.last - RESTRICTIONS.first + 1, { "ограничение ${it.place} ${it.speed}" }) { i, r ->
            text("S${RESTRICTIONS.first + i}", r.place); text("U${RESTRICTIONS.first + i}", r.speed)
        }
        fill(e.maneuvers.filter { it.start.isNotBlank() || it.end.isNotBlank() }, 3, { "манёвры ${it.station} ${it.start}-${it.end}" }) { i, m ->
            time("L${25 + i}", m.start); time("M${25 + i}", m.end)
        }
        fill(e.journeyWithChanges(), STOPS.last - STOPS.first + 1, { (stop) -> "${stop.place} ${stop.arrival}-${stop.departure} ${stop.note}" }) { i, (stop, train) ->
            val row = STOPS.first + i
            if (train != null) {
                text("N$row", train.trainNumber.ifBlank { NO_NUMBER })
                text("O$row", train.nettoT); text("P$row", train.bruttoT); text("Q$row", train.axles); text("R$row", train.condLength)
            }
            text("A$row", stop.place.trim())
            time("B$row", stop.arrival); time("C$row", stop.departure)
            text("G$row", (stop.note.trim() + if (stop.warning.isBlank()) "" else " $WARNING_MARK ${stop.warning.trim()}").trim())
            time("L$row", stop.offRouteArrival); time("M$row", stop.offRouteDeparture)
            if (stop.sideTrack) text("K$row", "да")
            if (stop.printedComment.isNotEmpty()) put("${CommentRepair.COLUMN}$row", CellValue.Text(stop.printedComment))
            if (stop.printOffRoute) text("${StripRepair.MARK_COLUMN}$row", "да")
        }

        if (e.trainChanges.isNotEmpty()) {
            e.brakeCalcAfterChanges().takeIf { it.isNotEmpty() }?.let { put(StampRepair.BRAKE_CALC, CellValue.Text(it.joinToString("\n"))) }
            fun framed(cell: String, value: CellValue) = put(cell, CellValue.Styled(value, "U24"))
            framed(CHANGE_FORCE_TITLE, CellValue.Text("Изменение")); framed("X25", CellValue.Text("Потребн.")); framed("Y25", CellValue.Text("Фактич."))
            fill(e.compositions().drop(1).zip(e.trainChanges), CHANGE_FORCES.count() - 1, { (train, change) ->
                "нажатие после изменения, ${change.place}: " + (forces(train)?.let { "потребное ${it.first}, фактическое ${it.second}" } ?: "нет")
            }) { i, (train, change) ->
                val row = CHANGE_FORCES.first + 1 + i
                val forces = forces(train)
                framed("W$row", textOrNumber(change.place))
                framed("X$row", forces?.let { CellValue.Number(it.first) } ?: CellValue.Empty)
                framed("Y$row", forces?.let { CellValue.Number(it.second) } ?: CellValue.Empty)
            }
        }

        // После загрузки из Excel то же самое уже может стоять в примечаниях.
        notes.removeAll { it in e.notes }
        e.notes.lines().filterTo(notes) { it.isNotBlank() }
        e.dokDecoding.lines().filterTo(notes) { it.isNotBlank() }
        val orders = e.orders.take(ORDERS.last - ORDERS.first + 1)
        orders.forEachIndexed { i, order ->
            text("F${ORDERS.first + i}", order.number); text("G${ORDERS.first + i}", order.subject)
            text("I${ORDERS.first + i}", order.confirmers.filter { it.isNotBlank() }.joinToString(" "))
        }
        e.orders.drop(orders.size).mapTo(notes) { "приказ №${it.number} ${it.subject} ${it.confirmers.joinToString(" ")}" }
        val freeRows = (ORDERS.first + orders.size..ORDERS.last).toList()
        if (freeRows.isEmpty()) {
            if (notes.isNotEmpty()) put("I${ORDERS.last}", CellValue.Text((listOf(orders.last().confirmers.joinToString(" ")) + notes).joinToString("; ")))
        } else {
            notes.take(freeRows.size - 1).forEachIndexed { i, note -> put("I${freeRows[i]}", CellValue.Text(note)) }
            val rest = notes.drop(freeRows.size - 1)
            if (rest.isNotEmpty()) put("I${freeRows.last()}", CellValue.Text(rest.joinToString("; ")))
        }
        return cells
    }

    /** Потребное и фактическое нажатие для справки; null — справку на этот состав ещё не заполнили. */
    private fun forces(train: RouteEntry): Pair<Double, Double>? {
        val required = train.certificateForce()?.takeIf { train.certificateFits() } ?: return null
        fun rounded(value: Double) = Math.round(value * 100) / 100.0
        return rounded(required.force) to rounded(train.brakeShoeTotals().totalForce)
    }

    internal fun blankCells(): MutableMap<String, CellValue> {
        val cells = linkedMapOf<String, CellValue>()
        fun clear(vararg names: String) = names.forEach { cells[it] = CellValue.Empty }
        fun clear(columns: List<String>, rows: IntRange) = rows.forEach { row -> columns.forEach { cells["$it$row"] = CellValue.Empty } }
        clear(*HourKind.values().mapNotNull { it.cell }.toTypedArray())
        clear(listOf("B"), 1..12)
        clear("B14", "C4", "C8", "C10", "C11", "C12", "C13")
        clear(listOf("E"), 1..7)
        clear("F5", "E11", "E12", "F12", "E13", "F13", "F14")
        clear(listOf("H", "J"), 2..8)
        clear("I8", "L8")
        clear(listOf("G", "H", "I", "J", "L", "M", "N", "O", "P", "Q", "R"), 12..14)
        clear(listOf("B", "C"), 16..19); clear(listOf("B", "C"), 21..24)
        clear(listOf("F", "G", "I"), ORDERS)
        clear("P17", "P18", "T13")
        clear(listOf("T"), BRAKES); clear(listOf("S"), OWN_BRAKES_FROM..BRAKES.last)
        clear(listOf("X", "Y", "Z", "AA", "AB"), 11..12)
        clear(listOf("AB", "AC", "AD", "AE"), 17..19)
        clear(listOf("Y", "AA", "AC"), 34..36)
        clear(listOf("L", "M"), 25..27)
        clear(listOf("A", "B", "C", "G", "K", "L", "M", "N", "O", "P", "Q", "R", StripRepair.MARK_COLUMN, CommentRepair.COLUMN), STOPS)
        clear(listOf("S", "U"), RESTRICTIONS)
        CHANGE_FORCE_CELLS.forEach { cells[it] = CellValue.Styled(CellValue.Empty, "Z25") }
        STAMP_CELLS.forEach { cells[it] = CellValue.Empty }
        cells["P8"] = CellValue.Text("нет")
        cells["X31"] = CellValue.Text("Нет")
        return cells
    }

    private fun yesNo(value: Boolean) = if (value) "да" else "нет"

    private fun textOrNumber(value: String): CellValue {
        val plain = value.trim()
        val number = plain.replace(',', '.')
        return when {
            plain.isEmpty() -> CellValue.Empty
            number.matches(Regex("0|[1-9]\\d{0,14}|(0|[1-9]\\d{0,9})\\.\\d{1,4}")) -> CellValue.Number(number.toDouble())
            else -> CellValue.Text(plain)
        }
    }

    private fun timeValue(value: String): CellValue =
        WorkTime.between("00:00", value)?.let { CellValue.Number(it / (24.0 * 60)) } ?: CellValue.Empty

    /** Дата Excel — число дней от 30.12.1899. */
    private fun excelDate(millis: Long): Double = Math.floorDiv(MoscowTime.wallClock(millis), 86_400_000L) + 25_569.0
}
