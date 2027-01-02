package ru.traindriver.routes.route

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SimpleWorkbookTest {
    private val day = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 30)
    private val norms = EnergyNormTable.parse(File("src/main/assets/energy_norms.csv").readText())

    private val full = RouteEntry(
        id = 7, dateMillis = day, routeNumber = "r1", yavka = "08:20", priemkaStart = "08:41", priemkaEnd = "09:26", sdachaPrevCrew = "07:59", kpVyhod = "09:43", locoNumber = "1743", locoSeries = "3ЭС5К",
        bruttoT = "6321", nettoT = "4123", axles = "284", condLength = "71", temperatureC = "-27", depotAssignment = "ТЧЭ-3", trainNumber = "2141", safetyDeviceType = "КЛУБ", safetyDeviceNumber = "d1",
        cassetteNumber = "d2", usavpNumber = "d3", cardNumber = "d4", assistantDriver = "Пётр <П> & К", assistantBadge = "55501", handoverRole = "h1", handoverName = "h2", receiverRole = "h3", receiverName = "h4",
        tractionMeters = listOf(EnergyMeter("100001", "200002")), regenMeters = listOf(EnergyMeter("100003", "100904")),
        fromStation = "Чита 1", toStation = "Хилок", branch = "b1", kpZahod = "18:31", sdachaStart = "18:02", sdachaEnd = "18:23", sdachaFinal = "19:04", notes = "n1", densityFact2 = "f2", densityFact4 = "f4",
        stops = listOf(Stop("Могзон", "10:11", "10:42", "w1", true, "s1", "10:13", "10:44", true, "s2"), Stop("6221", "12:05")),
        speedRestrictions = listOf(SpeedRestriction("6235", "40")), maneuvers = listOf(Maneuver("11:01", "11:32", "Яблоновая", listOf(ManeuverMove("m1", "за", "m2")))),
        passengerTrips = listOf(PassengerTrip("p1", "01:12", "05:23", "Поезд", "p2", "01:34", "05:15", "Хилок", "Чита 1")),
        tractionLegs = listOf(TractionLeg(TractionLeg.KIND_TOLKACH, "Сохондо", "Тургутуй", listOf(TractionLocomotive("ВЛ85", "l1")))), orders = listOf(OrderItem("o1", "o2", listOf("o3", "o4"))),
        brakeShoeRows = listOf(BrakeShoeRow("k1", "k2", "k3")), trainChanges = listOf(TrainChange("Загарино", "t1", "t2", "t3", "t4", "t5", listOf(BrakeShoeRow("t6", "t7", "t8")), "t9", "t0")),
        extraCertificates = listOf(ExtraCertificate("c1", "c2", "c3", "c4", listOf(BrakeShoeRow("c5", "c6", "c7")), "c8", "c9", true)), certificatePassed = true, brakeTests = listOf(BrakeTest("x1", "x2", "x3")),
        autopilotPercent = "77", autopilotTrips = listOf(AutopilotTrip("311", "209")), brakeCertificates = listOf(IssuedDocument(day, "03:03", "v1", "v2", "v3", "v4", "v5", listOf("снимок.jpg"))),
        warningForms = listOf(IssuedDocument(day, text = "v6")), reports = listOf(IssuedDocument(day, text = "v7")), otherDocuments = listOf(IssuedDocument(day, text = "v8")), dokDecoding = "v9"
    )

    private fun write(routes: List<RouteEntry>, months: List<String> = listOf("2026-09"), all: List<RouteEntry> = routes, manual: Map<String, Map<HourKind, Int>> = emptyMap()) =
        File.createTempFile("simple", ".xlsx").apply { deleteOnExit() }.also { file -> file.outputStream().use { SimpleWorkbook.write(it, routes, months, all, manual, norms) } }

    private fun cells(file: File) = XlsxTemplate(file).let { it.read(it.sheets.keys.toList()) }

    private fun leaves(value: Any?): List<String> = when (value) {
        is JSONObject -> value.keys().asSequence().toList().filter { it != "files" }.flatMap { leaves(value.get(it)) }
        is JSONArray -> (0 until value.length()).flatMap { leaves(value.get(it)) }
        is String -> listOf(value)
        else -> emptyList()
    }

    /** Ни одно поле не потеряно: каждое записанное слово видно на каком-нибудь листе. */
    @Test fun everyFieldIsVisible() {
        val sheets = cells(write(listOf(full))).filterKeys { it != "Данные программы" }
        assertEquals(listOf("Сентябрь 2026", "По месяцам", "Остановки", "Подробно"), sheets.keys.toList())
        val seen = sheets.values.flatMap { it.values }.joinToString("\n") { value -> if (value is CellValue.Number) "${RouteWorkbookReader.plain(value.value)}\n${WorkTime.format(Math.round(value.value * 1440).toInt().mod(1440)).padStart(5, '0')}" else (value as CellValue.Text).value }
        assertEquals(emptyList<String>(), leaves(RoutesStore.toJson(full)).filter { it.isNotBlank() && it !in seen && it != "чётное" })
    }

    @Test fun comesBackUnchanged() {
        val long = full.copy(id = 8, dateMillis = MoscowTime.shiftDays(day, 1), notes = (1..60_000).joinToString(" ") { "${it * 7919 % 10007}" })
        val hours = mapOf("2026-09" to mapOf(HourKind.NORM to 9000), "2026-10" to mapOf(HourKind.NORM to 1))
        val copy = SimpleWorkbook.read(write(listOf(long, full), manual = hours))!!
        assertEquals(listOf(full, long).map { SimpleWorkbook.asInFile(it) }, copy.routes)
        assertEquals(full.copy(tractionMeters = emptyList(), regenMeters = emptyList(), brakeCertificates = emptyList()), copy.routes[0].copy(tractionMeters = emptyList(), regenMeters = emptyList(), brakeCertificates = emptyList()))
        assertEquals(hours - "2026-10", copy.manual)
    }

    /** У каждого месяца свой лист; переходная поездка — на обоих, по частям, и строки складываются в итог месяца. */
    @Test fun everyMonthHasItsSheet() {
        val border = full.copy(passengerTrips = emptyList())
        val other = border.copy(id = 9, dateMillis = MoscowTime.shiftDays(day, 5), sdachaFinal = "15:00", trainNumber = "1234")
        val early = border.copy(id = 10, dateMillis = MoscowTime.shiftDays(day, -5), sdachaFinal = "15:00", trainNumber = "1111")
        val book = cells(write(listOf(other, border, early), listOf("2026-10", "2026-09")))
        assertEquals(listOf("По месяцам", "Сентябрь 2026", "Октябрь 2026", "Остановки", "Подробно", "Данные программы"), book.keys.toList())
        fun number(sheet: String, cell: String) = (book.getValue(sheet)[cell] as? CellValue.Number)?.value
        fun minutes(sheet: String, cell: String) = number(sheet, cell)?.let { Math.round(it * 1440).toInt() }
        assertEquals(listOf(1111.0, 2141.0, null), (2..4).map { number("Сентябрь 2026", "J$it") })
        assertEquals(listOf(2141.0, 1234.0, null), (2..4).map { number("Октябрь 2026", "J$it") })
        assertEquals(listOf(8 * 60 + 20, 18 * 60), listOf("D3", "E3").map { minutes("Сентябрь 2026", it) })
        assertEquals(listOf(18 * 60, 19 * 60 + 4, 64), listOf("D2", "E2", "H2").map { minutes("Октябрь 2026", it) })
        // Электроэнергия переходной поездки — только в одном месяце.
        assertEquals(listOf(true, false), listOf(number("Сентябрь 2026", "S3"), number("Октябрь 2026", "S2")).map { it != null })
        listOf("Сентябрь 2026", "Октябрь 2026").forEachIndexed { i, month ->
            for ((column, total) in listOf("F" to "D", "H" to "F", "I" to "G")) assertEquals("$month $column", minutes("По месяцам", "$total${i + 2}"), (2..3).sumOf { minutes(month, "$column$it") ?: 0 })
            assertEquals(month, number("По месяцам", "I${i + 2}")!!, (2..3).sumOf { number(month, "S$it") ?: 0.0 }, 0.02)
        }
    }

    /** Переходная поездка: строка одна, а часы у каждого месяца свои. */
    @Test fun monthsShareHours() {
        val sheet = cells(write(listOf(full), listOf("2026-09", "2026-10"))).getValue("По месяцам")
        fun total(row: Int) = (sheet["F$row"] as? CellValue.Number)?.let { Math.round(it.value * 1440).toInt() }
        val parts = MonthSplit.parts(full)
        assertEquals(listOf("Сентябрь 2026", "Октябрь 2026"), listOf("A2", "A3").map { (sheet[it] as CellValue.Text).value })
        assertEquals(parts.map { it.total }, listOf(total(2), total(3)).take(parts.size))
    }

    @Test fun comparison() {
        val other = full.copy(id = 9, dateMillis = MoscowTime.shiftDays(day, -3))
        val file = SimpleWorkbook.read(write(listOf(full, other)))!!.routes
        fun counts(stored: List<RouteEntry>) = SimpleWorkbook.compare(file, stored).let { Triple(it.added.size, it.changed.size, it.same) }
        assertEquals(Triple(2, 0, 0), counts(emptyList()))
        assertEquals(Triple(0, 0, 2), counts(listOf(full, other)))
        // Та же поездка под другим номером.
        assertEquals(Triple(1, 0, 1), counts(listOf(full.copy(id = 100))))
        val changed = SimpleWorkbook.compare(file, listOf(full.copy(id = 100, axles = "1", brakeCertificates = full.brakeCertificates + IssuedDocument(day, text = "нет в файле", files = listOf("б.jpg"))))).changed.single()
        assertEquals(Triple(100L, "284", listOf(listOf("снимок.jpg"), listOf("б.jpg"))), Triple(changed.id, changed.axles, changed.brakeCertificates.map { it.files }))
    }

    @Test fun otherTablesAreNotTaken() {
        val file = write(listOf(full))
        val plain = File.createTempFile("plain", ".xlsx").apply { deleteOnExit() }
        java.util.zip.ZipFile(file).use { zip ->
            java.util.zip.ZipOutputStream(plain.outputStream()).use { out ->
                for (entry in zip.entries()) {
                    out.putNextEntry(java.util.zip.ZipEntry(entry.name))
                    out.write(zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8).replace("Данные программы", "Лист").toByteArray())
                    out.closeEntry()
                }
            }
        }
        assertNull(SimpleWorkbook.read(plain))
        assertTrue(file.length() < 12_000)
    }
}
