package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class RouteWorkbookTest {

    private fun number(value: Double) = CellValue.Number(value)

    /** Маленькая таблица с теми же именами листов, что в маршрутном листе. */
    private fun template(names: List<String> = listOf("1", "2", "Итог", "Данные")): File = File.createTempFile("table", ".xlsx").apply {
        deleteOnExit()
        val sheet = """<worksheet><sheetData><row r="1" ht="15"><c r="A1" t="s"><v>0</v></c><c r="B1" s="7"><v>555</v></c><c r="C1" s="3" t="str"><f>B1&amp;"x"</f><v xml:space="preserve">555x </v></c></row>""" +
            """<row r="2"><c r="B2" s="9"/><c r="D2" s="1"/></row><row r="10"/></sheetData></worksheet>"""
        val files = mapOf(
            "xl/workbook.xml" to "<workbook><sheets>" + names.mapIndexed { i, n -> "<sheet name=\"$n\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets><bookViews><workbookView activeTab=\"${names.indexOf("Итог")}\"/></bookViews>" +
                "<definedNames><definedName name=\"a\" localSheetId=\"1\">x</definedName><definedName name=\"b\" localSheetId=\"${names.indexOf("Итог")}\">y</definedName><definedName name=\"c\">z</definedName></definedNames>" +
                "<calcPr calcId=\"1\"/></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships>" + names.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"t\" Target=\"worksheets/s$it.xml\"/>" } + "<Relationship Id=\"rId99\" Type=\"c\" Target=\"calcChain.xml\"/></Relationships>",
            "xl/calcChain.xml" to "<calcChain/>",
            "[Content_Types].xml" to "<Types><Override PartName=\"/xl/worksheets/s0.xml\"/><Override PartName=\"/xl/worksheets/s1.xml\"/><Override PartName=\"/xl/calcChain.xml\"/></Types>"
        ) + names.indices.associate { "xl/worksheets/s$it.xml" to sheet }
        ZipOutputStream(outputStream()).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }

    @Test
    fun fillsSheetsInOrderAndKeepsFormulas() {
        val day = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 1)
        val routes = listOf(RouteEntry(id = 1, dateMillis = MoscowTime.shiftDays(day, 1), routeNumber = "2"), RouteEntry(id = 2, dateMillis = day, routeNumber = "1<", fromStation = "Чита 1"))
        val out = File.createTempFile("out", ".xlsx").apply { deleteOnExit() }
        out.outputStream().use { RouteWorkbook.write(template(), routes, it) }
        ZipFile(out).use { zip ->
            fun read(name: String) = zip.getInputStream(zip.getEntry(name)).readBytes().toString(Charsets.UTF_8)
            val first = read("xl/worksheets/s0.xml")
            assertTrue(first, """<row r="1" ht="15"><c r="A1" t="s"><v>0</v></c><c r="B1" s="7" t="inlineStr"><is><t xml:space="preserve">1&lt;</t></is></c><c r="C1" s="3"><f>B1&amp;"x"</f></c>""" in first)
            assertTrue(first, """<c r="B2" s="9"><v>46266</v></c>""" in first)
            assertTrue(first, """<row r="10"><c r="B10" t="inlineStr"><is><t xml:space="preserve">Чита 1</t></is></c></row>""" in first)
            assertTrue("""<c r="B1" s="7"><v>2</v></c>""" in read("xl/worksheets/s1.xml"))
            assertTrue("""<v>555</v></c><c r="C1" s="3"><f>""" in read("xl/worksheets/s2.xml"))
            assertTrue("555x </v>" in read("xl/worksheets/s3.xml"))
            assertTrue("fullCalcOnLoad=\"1\"" in read("xl/workbook.xml"))
        }
        assertTrue(runCatching { RouteWorkbook.write(template(), List(3) { RouteEntry(id = 1, dateMillis = day) }, out.outputStream()) }.isFailure)
    }

    @Test
    fun tableWithThirtySheets() {
        val day = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 1)
        val table = template((1..30).map { "$it" } + listOf("Итог", "Данные", "Нормы эл. эн."))
        assertEquals(30, RouteWorkbook.tripSheets(XlsxTemplate(table)))
        val out = File.createTempFile("out", ".xlsx").apply { deleteOnExit() }
        out.outputStream().use { stream -> RouteWorkbook.write(table, List(30) { RouteEntry(id = 1L + it, dateMillis = MoscowTime.shiftDays(day, it), routeNumber = "${100 + it}") }, stream) }
        ZipFile(out).use { zip -> assertTrue("<v>129</v>" in zip.getInputStream(zip.getEntry("xl/worksheets/s29.xml")).readBytes().toString(Charsets.UTF_8)) }
    }

    @Test
    fun removesUnusedSheets() {
        val day = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 1)
        val out = File.createTempFile("out", ".xlsx").apply { deleteOnExit() }
        out.outputStream().use { RouteWorkbook.write(template(listOf("1", "2", "3", "Итог", "Данные")), listOf(RouteEntry(id = 1, dateMillis = day)), it) }
        assertEquals(listOf("1", "Итог", "Данные"), XlsxTemplate(out).sheets.keys.toList())
        ZipFile(out).use { zip ->
            fun read(name: String) = zip.getInputStream(zip.getEntry(name)).readBytes().toString(Charsets.UTF_8)
            assertEquals(listOf("s0", "s3", "s4"), zip.entries().toList().map { it.name }.filter { "worksheets/" in it }.map { it.substringAfterLast('/').substringBefore('.') }.sorted())
            assertTrue("calcChain" !in read("xl/_rels/workbook.xml.rels") && "s1.xml" !in read("xl/_rels/workbook.xml.rels"))
            assertEquals("<Types><Override PartName=\"/xl/worksheets/s0.xml\"/></Types>", read("[Content_Types].xml"))
            val book = read("xl/workbook.xml")
            assertTrue(book, "activeTab=\"1\"" in book && "<definedName name=\"b\" localSheetId=\"1\">y</definedName><definedName name=\"c\">z</definedName></definedNames>" in book && "name=\"a\"" !in book)
        }
    }

    @Test
    fun cellsMatchWorkbookLayout() {
        val cells = RouteWorkbook.cells(
            RouteEntry(
                id = 1, dateMillis = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 1), yavka = "12:00", temperatureC = "-30", fromStation = "Чита 1", toStation = "6386", branch = "Юг",
                locoNumber = "1614/1743", regenMetersOk = false, notes = "без РТ", reports = listOf(IssuedDocument(MoscowTime.withDate(1_766_000_000_000, 2026, 8, 1), "14:00", "Чита 1", "первая\nвторая")), tractionMeters = List(5) { EnergyMeter("1$it", "2$it") },
                orders = listOf(OrderItem("5", "проезд", listOf("Первый", "Второй"))),
                stops = listOf(Stop("Чита 1", "", "14:24", sideTrack = true, note = "2А путь"), Stop("6234", "16:00", "17:00", offRouteArrival = "18:00"), Stop("Карымская", "20:03")),
                maneuvers = listOf(Maneuver("20:10", "20:24", "Карымская", listOf(ManeuverMove("114 путь", "за", "М146"), ManeuverMove("М146", "до", "М2"))))
            )
        )
        assertEquals(number(46_266.0), cells["B2"])
        assertEquals(number(0.5), cells["B3"])
        assertEquals(CellValue.Empty, cells["B4"])
        assertEquals(number(30.0), cells["F14"])
        assertEquals(number(6386.0), cells["C10"])
        assertEquals(CellValue.Text("Юг"), cells["E11"])
        assertEquals(CellValue.Text("1614/1743"), cells["E2"])
        assertEquals(CellValue.Text("нет"), cells["H27"])
        assertEquals(CellValue.Text("Первый Второй"), cells["I16"])
        assertEquals(CellValue.Text("тяга: принято 14, сдано 24"), cells["I17"])
        assertEquals(CellValue.Text("рапорт 01.09.2026 14:00 Чита 1 первая вторая"), cells["I18"])
        assertEquals(CellValue.Text("без РТ"), cells["I19"])
        assertEquals(CellValue.Text("да"), cells["K30"])
        assertEquals(number(6234.0), cells["A31"])
        assertEquals(number(16 / 24.0), cells["B31"])
        assertEquals(number(0.75), cells["L31"])
        assertEquals(CellValue.Empty, cells["M31"])
        assertEquals(CellValue.Text("ман. 114 путь-М146 → М2"), cells["G33"])
        assertEquals(CellValue.Empty, cells["A34"])
    }

    @Test
    fun documentCommentGoesToNotesOnce() {
        val day = 1_788_220_800_000
        val e = RouteEntry(id = 1, dateMillis = day, brakeCertificates = listOf(IssuedDocument(day, "02:18", "Хилок", "отцепка", weight = "5000")))
        val note = "ВУ-45 01.09.2026 02:18 Хилок вес 5000 отцепка"
        fun count(e: RouteEntry) = RouteWorkbook.cells(e).values.count { it is CellValue.Text && note in it.value }
        assertEquals(1, count(e))
        assertEquals(1, count(e.copy(notes = note)))
    }
}
