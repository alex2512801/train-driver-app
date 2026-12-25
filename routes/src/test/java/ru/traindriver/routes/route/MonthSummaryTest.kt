package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class MonthSummaryTest {
    private val table = EnergyNormTable.parse(File("src/main/assets/energy_norms.csv").readText())
    private val noon = 1_767_258_000_000L // 1 января 2026, 12:00 по Москве

    private fun leg(day: Int, from: String, to: String, start: String, end: String, vararg rides: PassengerTrip, month: Int = 8) = RouteEntry(
        id = month * 100L + day, dateMillis = MoscowTime.withDate(noon, 2026, month, day), yavka = start, sdachaFinal = end,
        fromStation = from, toStation = to, passengerTrips = rides.toList()
    )

    private fun ride(from: String, to: String, start: String, end: String) = PassengerTrip(yavka = start, sdacha = end, from = from, to = to)

    @Test
    fun restAfterTrip() {
        val there = leg(1, "Чита 1", "Карымская", "12:40", "21:20")
        val back = leg(2, "Карымская", "Шилка", "02:40", "15:40", ride("Шилка", "Чита 1", "15:40", "02:10"))
        val (first, last) = MonthSummary(listOf(back, there), "2026-09", table).legs
        assertEquals(there, first.route)
        assertNull(first.homeRest)
        assertEquals(5 * 60 + 20, last.restBefore)
        assertEquals(32 * 60 + 10, last.tripMinutes)
        assertEquals(78 * 60 + 37, last.homeRest)
        assertEquals(102 * 60 + 37, last.homeRestWithDayOff)
        assertEquals(2, last.nights)
        val columns = MonthSummary(listOf(back, there), "2026-09", table).columns()
        assertEquals(listOf("", "03.09 23:00"), columns.last().cells)
        assertEquals("21:40", columns.first { it.title == "На работе" }.total)
        assertEquals("10:30", columns.first { it.title == "Итого пассаж." }.total)
    }

    @Test
    fun shortTripRestsAtLeastSixteenHours() {
        val leg = MonthSummary(listOf(leg(5, "Чита 1", "Чита 1", "08:00", "10:00")), "2026-09", table).legs.single()
        assertEquals(16 * 60, leg.homeRest)
        assertEquals(48 * 60, leg.homeRestWithDayOff)
    }

    /** Пассажиром накануне вечером, поезд — после полуночи: дата маршрута относится к поезду. */
    @Test
    fun rideBeforeTrainStartsThePreviousDay() {
        val leg = MonthSummary(listOf(leg(7, "Солнцевая", "Чита 1", "00:30", "08:00", ride("Шилка", "Солнцевая", "22:00", "00:20"))), "2026-09", table).legs.single()
        assertEquals(10L * 60, leg.span!!.second - leg.span!!.first)
    }

    @Test
    fun tripStartedLastMonthOrLeftUnfinished() {
        val there = leg(31, "Чита 1", "Карымская", "10:00", "18:00", month = 7)
        val back = leg(1, "Карымская", "Чита 1", "04:00", "12:00")
        assertEquals(16 * 60, MonthSummary(listOf(there, back), "2026-09", table).legs.single().tripMinutes)
        // Возвращение не записано, следующая поездка опять из дома.
        val next = leg(9, "Чита 1", "Чита 1", "08:00", "18:00")
        assertEquals(10 * 60, MonthSummary(listOf(there, next), "2026-09", table).legs.single().tripMinutes)
        // Без времени сдачи отдых не считается.
        assertNull(MonthSummary(listOf(there, back.copy(sdachaFinal = "")), "2026-09", table).legs.single().homeRest)
    }
}
