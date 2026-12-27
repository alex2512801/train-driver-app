package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopCommentTest {
    private val stops = listOf(Stop("Чита 1", "", "10:00", comment = "Ждали помощника"), Stop("6234", "11:00", "11:20"), Stop("Карымская", "12:00", "", comment = "Сдали на путь"))
    private val route = RouteEntry(id = 1, dateMillis = 1_788_220_800_000L, stops = stops)

    @Test
    fun commentStaysInTheProgram() {
        val plain = route.copy(stops = stops.map { it.copy(comment = "") })
        assertEquals(plain.stopsLog(), route.stopsLog())
        assertEquals(RouteWorkbook.cells(plain, true), RouteWorkbook.cells(route, true))
        assertEquals(emptyList<Stop>(), route.copy(stops = listOf(Stop(comment = "Пусто"))).journeyRows())
    }

    @Test
    fun loadingFromExcelKeepsComments() {
        val table = route.copy(stops = listOf(Stop("Чита 1", "", "10:05"), Stop("6234", "11:00", "11:20"), Stop("вх Карымская", "12:00", "")))
        assertEquals(listOf("Ждали помощника", "", "Сдали на путь"), table.keepingFilesOf(route).stops.map { it.comment })
    }

    @Test
    fun markedCommentIsPrintedAfterTime() {
        val marked = route.copy(stops = listOf(
            Stop("Чита 1", "", "10:00", note = "3 путь", comment = "Ждали помощника", printComment = true), Stop("6234", "11:00", "11:20", comment = "Для себя"),
            Stop("6240", "11:30", "11:40", comment = "Обгон", printComment = true), Stop("вх. Карымская", "12:00", "12:05", comment = "Занят путь", printComment = true)
        ))
        assertEquals(
            "ст. Чита 1 3 путь\n10:00\nЖдали помощника\n6234 км 11:00 - 11:20 (0:20)\n6240 км 11:30 - 11:40 (0:10)\nОбгон\nвх. Карымская\n12:00 - 12:05 (0:05)\nЗанят путь",
            marked.stopsLog()
        )
        val cells = RouteWorkbook.cells(marked)
        assertEquals(listOf(CellValue.Text("Ждали помощника"), CellValue.Empty, CellValue.Text("Обгон")), listOf(30, 31, 32).map { cells["CW$it"] })
        // Из таблицы возвращаются отмеченные, а записанный для себя остаётся от прежней поездки.
        val table = RouteWorkbookReader.entry(cells, 1, route.dateMillis)
        assertEquals(marked.stops.map { if (it.printComment) it else it.copy(comment = "") }, table.stops)
        assertEquals(marked.stops, table.keepingFilesOf(marked).stops)
    }

    @Test
    fun columnIsAddedOnce() {
        val sheet = "<dimension ref=\"A1:CV150\"/><cols><col min=\"101\" max=\"109\" width=\"9\" style=\"5\"/></cols><row r=\"30\" spans=\"1:100\"><c r=\"CR30\"><f t=\"shared\" si=\"2\">IF(A30=\"\",\"\",B30)</f></c></row>"
        val fixed = CommentRepair.repair(sheet)
        assertTrue(fixed, "IF(A30=\"\",\"\",B30)&amp;IF(OR(A30=\"\",CW30=\"\"),\"\",CHAR(13)&amp;CHAR(10)&amp;CW30)</f>" in fixed)
        assertTrue(fixed, "A1:CW150" in fixed && "<col width=\"45\" customWidth=\"1\" min=\"101\" max=\"101\" style=\"5\"/><col min=\"102\" max=\"109\" width=\"9\" style=\"5\"/>" in fixed)
        assertEquals(fixed, CommentRepair.repair(fixed))
    }
}
