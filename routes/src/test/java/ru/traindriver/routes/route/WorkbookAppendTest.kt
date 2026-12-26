package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WorkbookAppendTest {
    private val month = "2026-09"
    private val day = MoscowTime.withDate(1_767_258_000_000L, 2026, 8, 1)

    private fun trip(id: Long, date: Int, start: String, end: String) =
        RouteEntry(id = id, dateMillis = MoscowTime.shiftDays(day, date - 1), yavka = start, sdachaFinal = end, trainNumber = "$id")

    /** Таблица с подписями маршрутного листа; [fonts] — шрифты книги, подписи набраны последним. */
    private fun table(sheets: List<String>, fonts: List<String> = listOf("a")): File = File.createTempFile("table", ".xlsx").apply {
        deleteOnExit()
        val names = sheets + listOf("Итог", "Данные")
        val rows = RouteWorkbookReader.LABELS.entries.groupBy { it.key.dropWhile { c -> c.isLetter() }.toInt() }
        val sheet = "<worksheet><sheetData>" + (1..45).joinToString("") { row ->
            "<row r=\"$row\">" + rows[row].orEmpty().joinToString("") { (cell, label) -> "<c r=\"$cell\" s=\"${fonts.size - 1}\" t=\"inlineStr\"><is><t>$label</t></is></c>" } + "</row>"
        } + "</sheetData></worksheet>"
        val files = mapOf(
            "xl/workbook.xml" to "<workbook><sheets>" + names.mapIndexed { i, n -> "<sheet name=\"$n\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets><calcPr calcId=\"1\"/></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships>" + names.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"t\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } + "</Relationships>",
            "[Content_Types].xml" to "<Types></Types>",
            "xl/styles.xml" to "<styleSheet><fonts>${fonts.joinToString("") { "<font><name val=\"$it\"/></font>" }}</fonts><cellXfs>${fonts.indices.joinToString("") { "<xf numFmtId=\"0\" fontId=\"$it\"/>" }}</cellXfs></styleSheet>"
        ) + names.indices.associate { "xl/worksheets/sheet${it + 1}.xml" to sheet }
        ZipOutputStream(outputStream()).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }

    private fun file(write: (java.io.OutputStream) -> Unit) = File.createTempFile("out", ".xlsx").apply { deleteOnExit(); outputStream().use(write) }

    private val first = trip(1, 1, "08:00", "18:00")
    private val second = trip(2, 3, "08:00", "18:00")
    private val third = trip(3, 5, "08:00", "18:00")

    @Test
    fun newSheetComesWithItsStyle() {
        val mine = file { RouteWorkbook.write(table(listOf("1", "2")), listOf(first), it) }
        val template = table(listOf("1", "2", "3"), fonts = listOf("b", "c"))
        val result = file { WorkbookAppend(mine, month, listOf(first, second)).write(it, template, false) }
        val book = XlsxTemplate(result)
        assertEquals(listOf("1", "2", "Итог", "Данные"), book.sheets.keys.toList())
        assertEquals(listOf("1", "2"), RouteWorkbookReader.read(result, 1)!!.routes.map { it.trainNumber })
        val styles = book.part("xl/styles.xml")!!
        assertTrue(styles, "<name val=\"a\"/></font><font><name val=\"b\"/></font><font><name val=\"c\"/></font></fonts>" in styles)
        assertTrue("s=\"2\"" in book.part(book.sheets.getValue("2"))!!)
        assertTrue(WorkbookAppend(result, month, listOf(first, second)).nothingToDo)
    }

    @Test
    fun editsInExcelStay() {
        val mine = file { RouteWorkbook.write(table(listOf("1", "2", "3")), listOf(first, second), it) }
        // В Excel сдвинули явку и вписали вес.
        val edited = file { XlsxTemplate(mine).write(it, mapOf("2" to mapOf("B3" to CellValue.Number(0.375), "E5" to CellValue.Number(1500.0))), emptySet()) }
        val append = WorkbookAppend(edited, month, listOf(first, second, third))
        assertEquals(listOf("3"), append.added.map { it.sheet })
        assertTrue(append.changed.isEmpty())
        val after = RouteWorkbookReader.read(file { append.write(it, table(listOf("1", "2", "3")), false) }, 1)!!.routes
        assertEquals(listOf("08:00", "09:00", "08:00"), after.map { it.yavka })
        assertEquals("1500", after[1].nettoT)
        // Поездку поправили в программе: заменяется только с разрешения.
        val changed = WorkbookAppend(edited, month, listOf(first, second.copy(axles = "240")))
        assertEquals(listOf("2"), changed.changed.map { it.sheet })
        assertEquals("240", RouteWorkbookReader.read(file { changed.write(it, null, true) }, 1)!!.routes[1].axles)
        assertEquals("", RouteWorkbookReader.read(file { changed.write(it, null, false) }, 1)!!.routes[1].axles)
    }

    @Test
    fun missedTripAndOtherMonth() {
        val mine = file { RouteWorkbook.write(table(listOf("1", "2", "3")), listOf(first, third), it) }
        val append = WorkbookAppend(mine, month, listOf(first, second, third))
        assertEquals(listOf(second), append.late)
        assertTrue(append.nothingToDo)
        assertTrue(runCatching { WorkbookAppend(mine, "2026-10", emptyList()) }.exceptionOrNull() is WorkbookAppend.NotSuitable)
    }
}
