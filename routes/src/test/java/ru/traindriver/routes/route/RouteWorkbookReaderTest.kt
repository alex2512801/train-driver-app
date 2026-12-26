package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RouteWorkbookReaderTest {

    private val day = MoscowTime.withDate(1_767_258_000_000, 2026, 8, 1)

    private fun table(sheets: Map<String, String>, shared: String = ""): File = File.createTempFile("table", ".xlsx").apply {
        deleteOnExit()
        val names = sheets.keys.toList()
        val files = mapOf(
            "xl/workbook.xml" to "<workbook><sheets>" + names.mapIndexed { i, n -> "<sheet name=\"$n\" r:id=\"r$i\"/>" }.joinToString("") + "</sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships>" + names.indices.joinToString("") { "<Relationship Id=\"r$it\" Target=\"worksheets/s$it.xml\"/>" } + "</Relationships>",
            "xl/sharedStrings.xml" to "<sst>$shared</sst>"
        ) + names.mapIndexed { i, n -> "xl/worksheets/s$i.xml" to "<worksheet><sheetData>${sheets[n]}</sheetData></worksheet>" }
        ZipOutputStream(outputStream()).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }

    private fun trip() = RouteEntry(
        id = 7, dateMillis = day, routeNumber = "228", yavka = "00:00", priemkaStart = "13:32", priemkaEnd = "13:45", sdachaPrevCrew = "13:46",
        kpVyhod = "13:50", kpZahod = "20:24", sdachaStart = "20:26", sdachaEnd = "20:50", sdachaFinal = "21:20",
        fromStation = "Чита 1", toStation = "6386", branch = "Юг", safetyDeviceType = "БИЛ-УТ", safetyDeviceNumber = "23083", cassetteNumber = "16109821",
        usavpNumber = "неисправен", cardNumber = "ЕС82", assistantDriver = "Иванов И. И.", assistantBadge = "11", locoSeries = "3ЭС5К", locoNumber = "1614/1743",
        depotAssignment = "ТЧЭ-3", trainNumber = "9622", nettoT = "4989", bruttoT = "7065", axles = "324", condLength = "77", temperatureC = "-30",
        handoverRole = "ТЧЭ-3", handoverName = "Сидоров", receiverRole = "прогр.", receiverName = "Петров", certificatePassed = true,
        tractionMeters = listOf(EnergyMeter("100", "350"), EnergyMeter(), EnergyMeter("5", "6")), regenMeters = List(4) { EnergyMeter("1", "$it") },
        metersInHundredths = false, tractionMetersOk = false,
        passengerTrips = listOf(
            PassengerTrip("1", "08:00", "12:30", RouteEntry.VEHICLE_CAR, "", "09:00", "12:00", "Хилок", "Чита 1"),
            PassengerTrip("", "05:40", "", RouteEntry.VEHICLE_TRAIN, "70", "", "", "Шилка", "Чита 1")
        ),
        tractionLegs = listOf(TractionLeg(TractionLeg.KIND_DOUBLE, "А", "Б", listOf(TractionLocomotive("ВЛ85", "9"), TractionLocomotive("ВЛ80р", "10")))),
        orders = listOf(OrderItem("5", "св. 12-ти часов", listOf("ДНЦ Первый"))), notes = "без РТ\nвторая строка",
        autopilotTrips = listOf(AutopilotTrip("96", "79"), AutopilotTrip("49", "0")),
        brakeShoeRows = BrakeShoeCategories.DEFAULT.mapIndexed { i, r -> if (i == 4) r.copy(axles = "324") else r } + BrakeShoeRow("", "9.25", "4"),
        densityFact2 = "120", densityFact4 = "110", brakeTests = listOf(BrakeTest("6290", "7", "60")),
        brakeCertificates = listOf(IssuedDocument(MoscowTime.shiftDays(day, -1), "02:18", "Хилок")), warningForms = listOf(IssuedDocument(day, "13:19", "Чита 1"), IssuedDocument(day, "14:19", "")),
        speedRestrictions = listOf(SpeedRestriction("6221", "60"), SpeedRestriction("Хилок", "25")),
        stops = listOf(Stop("Чита 1", "", "14:24", note = "2А путь", offRouteArrival = "14:00", printOffRoute = true), Stop("6234", "16:04", "16:46", "ямы", true, "у сигнала"), Stop("Карымская", "20:03", "")),
        maneuvers = listOf(
            Maneuver("13:50", "14:00", "Чита 1", listOf(ManeuverMove("М273", "за", "М275"), ManeuverMove("М275", "за", "М137"))),
            Maneuver("20:05", "20:24", "Карымская", listOf(ManeuverMove("114 путь", "за", "М146"), ManeuverMove("М146", "на", "2 путь")))
        )
    )

    /** Что программа записала в таблицу, то она из неё и прочитает. */
    @Test
    fun readsBackWhatWasWritten() {
        for (e in listOf(trip(), trip().copy(fromStation = "6195", toStation = "6386"), trip().copy(fromStation = "Чита 1", toStation = "6250"), trip().copy(temperatureC = "5"), RouteEntry(id = 7, dateMillis = day)))
            assertEquals(e, RouteWorkbookReader.entry(RouteWorkbook.cells(e), 7, day))
    }

    @Test
    fun readsWholeFile() {
        val labels = "<row r=\"200\">" + RouteWorkbookReader.LABELS.map { (cell, label) -> "<c r=\"$cell\" t=\"inlineStr\"><is><t>$label </t></is></c>" }.joinToString("") + "</row>"
        val rows = labels + """<row r="1"><c r="B1" s="4"><v>228562</v></c></row><row r="2"><c r="B2" s="1"><v>46266</v></c></row>""" +
            """<row r="3"><c r="B3"><v>0.52777777777777779</v></c></row><row r="10"><c r="B10" t="s"><v>1</v></c><c r="C10" t="inlineStr"><is><t>Хилок</t></is></c></row>""" +
            """<row r="11"><c r="B11" t="str"><f>A1</f><v>БИЛ-УТ</v></c><c r="C11" t="e"><v>#N/A</v></c></row><row r="30"><c r="A30" t="s"><v>0</v></c><c r="N30"><v>99</v></c></row>"""
        val file = table(
            mapOf("1" to rows, "2" to """<row r="1"><c r="B1"/></row>""", "3" to """<row r="1"><c r="B1"><v>5</v></c></row>""", "Итог" to "", "Данные" to ""),
            "<si><t>Яблоновая</t></si><si><r><t xml:space=\"preserve\">Чита </t></r><r><t>1</t></r><rPh sb=\"0\"><t>х</t></rPh></si>"
        )
        val result = RouteWorkbookReader.read(file, 100)!!
        assertEquals(listOf("3"), result.skipped)
        val e = result.routes.single()
        assertEquals(listOf("100", "228562", "12:40", "Чита 1", "Хилок", "БИЛ-УТ", ""), listOf("${e.id}", e.routeNumber, e.yavka, e.fromStation, e.toStation, e.safetyDeviceType, e.safetyDeviceNumber))
        assertEquals("01.09.2026 12:00", MoscowTime.format("dd.MM.yyyy HH:mm").format(e.dateMillis))
        assertEquals(listOf(Stop("Яблоновая")), e.stops)
        assertEquals(listOf(TrainChange("Яблоновая", trainNumber = "99")), e.trainChanges)
        assertEquals("", e.notes)
        assertNull(RouteWorkbookReader.read(table(mapOf("Лист1" to rows)), 100))
        val other = RouteWorkbookReader.read(table(mapOf("1" to rows.replace("Вне маршрута", "Простой"), "Итог" to "", "Данные" to "")), 100)!!
        assertEquals(listOf("L28"), other.otherLayout)
        assertTrue(other.routes.isEmpty())
    }

    @Test
    fun tripIsKnownByDayAndYavka() {
        val e = trip()
        val keys = RouteWorkbookReader.byKey(listOf(e)).keys
        assertEquals(keys, RouteWorkbookReader.byKey(listOf(e.copy(dateMillis = day + 3_600_000, routeNumber = "1"))).keys)
        assertFalse(keys == RouteWorkbookReader.byKey(listOf(e.copy(yavka = "10:00"))).keys)
        assertFalse(keys == RouteWorkbookReader.byKey(listOf(e.copy(dateMillis = MoscowTime.shiftDays(day, 1)))).keys)
        assertEquals(2, RouteWorkbookReader.byKey(listOf(e.copy(yavka = ""), e.copy(yavka = ""))).size)
    }

    @Test
    fun summaryShowsDirectionAndPassengerTrips() {
        assertEquals("Карымская → Чита 1 (нечёт)", RouteEntry(id = 1, dateMillis = day, fromStation = "Карымская", toStation = "Чита 1").summary())
        assertEquals("Чита 1 → Карымская (чёт)", RouteEntry(id = 1, dateMillis = day, fromStation = "Чита 1", toStation = "Карымская").summary())
        assertEquals("пассажиром Шилка → Чита 1", RouteEntry(id = 1, dateMillis = day, passengerTrips = listOf(PassengerTrip(from = "Шилка", to = "Чита 1"))).summary())
        assertEquals("? → ?", RouteEntry(id = 1, dateMillis = day).summary())
    }
}
