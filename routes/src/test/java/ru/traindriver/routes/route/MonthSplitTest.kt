package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.traindriver.routes.route.MonthSplit.Part
import java.io.File

class MonthSplitTest {
    private val noon = 1_767_258_000_000L // 1 января 2026, 12:00 по Москве
    private val table = EnergyNormTable.parse(File("src/main/assets/energy_norms.csv").readText())

    private fun leg(month: Int, day: Int, start: String, end: String, vararg rides: PassengerTrip) = RouteEntry(
        id = month * 100L + day, dateMillis = MoscowTime.withDate(noon, 2026, month - 1, day), yavka = start, sdachaFinal = end,
        fromStation = "Чита 1", toStation = "Хилок", passengerTrips = rides.toList()
    )

    @Test
    fun splitsAtSixPmMoscowTime() {
        val e = leg(12, 31, "14:00", "02:30")
        assertEquals(listOf(Part("2026-12", 240, null, 120), Part("2027-01", 510, null, 360)), MonthSplit.parts(e))
        assertEquals("декабрь 4:00, январь 8:30", MonthSplit.label(e))
        assertEquals("2026-12", MonthSplit.mainMonth(e))
        assertEquals(TripTime.nightMinutes(e), MonthSplit.parts(e).sumOf { it.night })
    }

    @Test
    fun wholeTripsStayInOneMonth() {
        assertEquals("2026-09", MonthSplit.parts(leg(9, 30, "08:00", "18:00")).single().month)
        assertEquals("2026-10", MonthSplit.parts(leg(9, 30, "18:00", "03:00")).single().month)
        assertEquals("2026-10", MonthSplit.parts(leg(9, 30, "19:20", "")).single().month)
        assertEquals("2026-09", MonthSplit.parts(leg(9, 29, "14:00", "02:00")).single().month)
        assertEquals("2026-09", MonthSplit.parts(leg(9, 30, "", "")).single().month)
        assertNull(MonthSplit.label(leg(9, 29, "14:00", "02:00")))
    }

    @Test
    fun ridesAreSplitToo() {
        // Поезд до 17:00, потом пассажиром 17:00-23:00: час в сентябре, пять в октябре.
        val after = leg(9, 30, "08:00", "17:00", PassengerTrip(yavka = "17:00", sdacha = "23:00"))
        assertEquals(listOf(Part("2026-09", 540, 60, 120), Part("2026-10", null, 300, 300)), MonthSplit.parts(after))
        // Пассажиром накануне, дата маршрута — уже первое число.
        val before = leg(10, 1, "01:00", "09:00", PassengerTrip(yavka = "16:00", sdacha = "23:30"))
        assertEquals(listOf(Part("2026-09", null, 120, 120), Part("2026-10", 480, 330, 330)), MonthSplit.parts(before))
        assertEquals("2026-10", MonthSplit.mainMonth(before))
    }

    @Test
    fun monthsAddUpToTheWholeTrip() {
        val full = leg(9, 30, "14:00", "02:30")
        val september = MonthSummary(listOf(full), "2026-09", table)
        val october = MonthSummary(listOf(full), "2026-10", table)
        fun total(summary: MonthSummary, title: String) = summary.columns().first { it.title == title }.total
        assertEquals(listOf("4:00", "8:30"), listOf(total(september, "На работе"), total(october, "На работе")))
        assertEquals(listOf("2:00", "6:00"), listOf(total(september, "Ночные"), total(october, "Ночные")))
        val report = TripReport.month("2026-10", listOf(full), table)
        assertEquals("Поездок: 1, с поездом: 8:30", report[0])
        assertEquals("Из них переходных: 1 (время поделено в 18:00)", report[1])
    }
}
