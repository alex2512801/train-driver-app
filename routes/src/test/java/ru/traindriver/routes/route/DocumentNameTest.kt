package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentNameTest {
    private val trip = RouteEntry(id = 1, dateMillis = MoscowTime.withDate(1_766_000_000_000, 2026, 11, 24), fromStation = "Чита 1", toStation = "Шилка")

    @Test
    fun dayDirectionAndNumber() {
        assertEquals("ВУ-45 24.12 Ч-Ш", DocumentName.of("ВУ-45", trip, 1, 1))
        assertEquals(listOf("ДУ-61 24.12 Ч-Ш 1", "ДУ-61 24.12 Ч-Ш 2"), (1..2).map { DocumentName.of("ДУ-61", trip, it, 2) })
        assertEquals("ВУ-45 24.12 6250-К", DocumentName.of("ВУ-45", trip.copy(fromStation = "6250 км", toStation = "Карымская"), 1, 1))
        assertEquals("Рапорт 24.12", DocumentName.of("Рапорт", trip.copy(fromStation = "", toStation = ""), 1, 1))
    }
}
