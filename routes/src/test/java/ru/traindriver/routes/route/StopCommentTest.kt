package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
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
}
