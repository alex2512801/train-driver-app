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
        assertEquals(listOf("Поездок: 0, направлений: 1", "Ещё не окончена: 1", "С поездом: 8:30", "Переходных направлений: 1 (время поделено в 18:00)"), report.take(4))
    }

    @Test
    fun piecesEndAndStartAtSixPm() {
        val e = leg(12, 31, "14:00", "02:30").copy(tractionMeters = listOf(EnergyMeter("100", "200")), notes = "своё")
        val old = MonthSplit.piece(e, "2026-12")
        val new = MonthSplit.piece(e, "2027-01")
        assertEquals(listOf("14:00", "18:00", "18:00", "02:30"), listOf(old.yavka, old.sdachaFinal, new.yavka, new.sdachaFinal))
        assertEquals(listOf(e.tractionMeters, emptyList<EnergyMeter>()), listOf(old.tractionMeters, new.tractionMeters))
        assertEquals("переходная: декабрь 4:00, январь 8:30 (электроэнергия — декабрь)\nсвоё", new.notes)
        assertEquals(e, MonthSplit.join(new, old))
        assertEquals(listOf(true, true, false), listOf(MonthSplit.isPieceOf(old, e), MonthSplit.isPieceOf(new, e), MonthSplit.isPieceOf(e, e)))
        assertNull(MonthSplit.join(old, old))
        assertNull(MonthSplit.join(old, e))
        val whole = leg(9, 29, "14:00", "02:00")
        assertEquals(whole, MonthSplit.piece(whole, "2026-09"))
    }

    @Test
    fun rideCutInTwoIsJoinedBack() {
        val after = leg(9, 30, "08:00", "17:00", PassengerTrip(yavka = "17:00", sdacha = "23:00", from = "Хилок", to = "Чита 1"))
        val new = MonthSplit.piece(after, "2026-10")
        assertEquals(listOf("", "", "18:00", "23:00"), listOf(new.yavka, new.sdachaFinal, new.passengerTrips[0].yavka, new.passengerTrips[0].sdacha))
        assertEquals(after, MonthSplit.join(MonthSplit.piece(after, "2026-09"), new))
        val before = leg(10, 1, "01:00", "09:00", PassengerTrip(yavka = "16:00", sdacha = "23:30", from = "Хилок", to = "Чита 1"))
        val pieces = listOf("2026-09", "2026-10").map { MonthSplit.piece(before, it) }
        assertEquals(listOf("30.09", "01.10"), pieces.map { MoscowTime.format("dd.MM").format(it.dateMillis) })
        assertEquals(before, MonthSplit.join(pieces[0], pieces[1]))
    }
}
