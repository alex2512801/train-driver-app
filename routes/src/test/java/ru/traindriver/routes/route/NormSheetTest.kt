package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NormSheetTest {

    private fun workbook(rows: List<List<Any?>>): File {
        val cells = rows.mapIndexed { r, row ->
            "<row r=\"${r + 1}\">" + row.mapIndexed { c, value ->
                val place = "r=\"${'A' + c}${r + 1}\""
                when (value) { null -> "<c $place/>"; is String -> "<c $place t=\"inlineStr\"><is><t>$value</t></is></c>"; else -> "<c $place><v>$value</v></c>" }
            }.joinToString("") + "</row>"
        }.joinToString("")
        return File.createTempFile("norms", ".xlsx").apply {
            deleteOnExit()
            ZipOutputStream(outputStream()).use { zip ->
                for ((name, text) in mapOf(
                    "xl/workbook.xml" to "<workbook><sheets><sheet name=\"${NormSheet.NAME}\" sheetId=\"1\" r:id=\"r1\"/></sheets></workbook>",
                    "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"r1\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
                    "xl/worksheets/sheet1.xml" to "<worksheet><sheetData>$cells</sheetData></worksheet>"
                )) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray())
                }
            }
        }
    }

    private fun rows(second: String = "ПЗВ-Чита1", label: String = "РТ", norm: Any? = 10.5) = listOf(
        listOf("3ЭС5К"), listOf(null, 1, null, 2), listOf(null, "Чита1-ПЗВ", null, second), listOf(null, 1, 2, 3, 4), listOf(null, label, "Без РТ", "РТ", "Без РТ"),
        listOf(5, norm, 11, 12, "13,5"), listOf(6, 9, 10, null, 12)
    )

    private fun problem(rows: List<List<Any?>>) = runCatching { NormSheet.read(XlsxTemplate(workbook(rows))) }.exceptionOrNull()?.message ?: ""

    @Test
    fun sheetIsReadAndFilled() {
        val book = XlsxTemplate(workbook(rows()))
        val table = NormSheet.read(book)
        assertEquals(listOf(10.5, 11.0, 12.0, 13.5), listOf(1 to true, 1 to false, 2 to true, 2 to false).map { (section, regen) -> table.coefficient("3ЭС5К", 5, section, regen) })
        assertEquals(null, table.coefficient("3ЭС5К", 6, 2, true))
        assertTrue(NormSheet.changes(book, table).isEmpty())
        val other = NormSheet.read(XlsxTemplate(workbook(rows(norm = 20))))
        assertEquals(mapOf("B6" to CellValue.Number(20.0)), NormSheet.changes(book, other))
        assertEquals(1, other.differences(table).size)
    }

    @Test
    fun wrongSheetIsRefused() {
        assertTrue("должен быть участок «ПЗВ - Чита 1»" in problem(rows(second = "Хилок-ПЗВ")))
        assertTrue("должно быть «РТ»" in problem(rows(label = "Без РТ")))
        assertTrue("не число — 5 т на ось, ячейка B6" in problem(rows(norm = "нет")))
        assertTrue("не нашлась таблица норм" in problem(listOf(listOf("3ЭС5К"), listOf("2ЭС5К"))))
    }

    @Test
    fun tripTakesNormsOfItsMonth() {
        fun table(norm: Int) = EnergyNormTable.of(mapOf("3ЭС5К" to mapOf(20 to List<Double?>(78) { norm.toDouble() })))
        val all = table(50).withNewer(mapOf("2027-01" to table(40), "2027-03" to table(30)))
        assertEquals(listOf(50.0, 40.0, 40.0, 30.0), listOf("2026-12", "2027-01", "2027-02", "2027-05").map { all.on(it).coefficient("3ЭС5К", 20, 1, true) })
        fun trip(year: Int, month: Int, day: Int) = RouteEntry(id = 1, dateMillis = MoscowTime.withDate(0, year, month - 1, day), yavka = "19:00", sdachaFinal = "23:00",
            fromStation = "Чита 1", toStation = "Карымская", locoSeries = "3ЭС5К", bruttoT = "2000", axles = "100")
        val before = EnergyNorm.calculate(trip(2026, 12, 30), all).norm!!
        assertEquals(0.8, EnergyNorm.calculate(trip(2027, 1, 5), all).norm!! / before, 1e-9)
        // 31 декабря после 18:00 по Москве — уже январь.
        assertEquals(0.8, EnergyNorm.calculate(trip(2026, 12, 31), all).norm!! / before, 1e-9)
        assertFalse(table(50).hasNewer)
        assertEquals(40.0, EnergyNormTable.parse(all.on("2027-01").toText()).coefficient("3ЭС5К", 20, 39, false)!!, 0.0)
    }
}
