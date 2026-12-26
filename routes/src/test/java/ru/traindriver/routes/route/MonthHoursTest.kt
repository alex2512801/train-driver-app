package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class MonthHoursTest {
    private val table = EnergyNormTable.parse(File("src/main/assets/energy_norms.csv").readText())
    private val noon = 1_767_258_000_000L // 1 января 2026, 12:00 по Москве

    private fun trip(month: Int, day: Int, start: String, end: String, from: String = "Чита 1", to: String = "Карымская", vararg rides: PassengerTrip) = RouteEntry(
        id = month * 100L + day, dateMillis = MoscowTime.withDate(noon, 2026, month - 1, day), yavka = start, sdachaFinal = end,
        fromStation = from, toStation = to, passengerTrips = rides.toList()
    )

    @Test
    fun normWithoutDistractions() {
        val routes = listOf(trip(9, 1, "08:00", "18:00"), trip(9, 3, "06:00", "14:30", rides = arrayOf(PassengerTrip(yavka = "14:30", sdacha = "16:00"))))
        val plain = MonthHours("2026-09", routes)
        assertEquals(176 * 60, plain.norm)
        assertEquals(20 * 60, plain.total)
        assertEquals(156 * 60, plain.left)
        val sick = MonthHours("2026-09", routes, mapOf(HourKind.DISTRACTION to 160 * 60))
        assertEquals(16 * 60, sick.individualNorm)
        assertEquals(-4 * 60, sick.left)
        // Своя графиковая норма важнее календаря.
        assertEquals(100 * 60, MonthHours("2026-09", routes, mapOf(HourKind.NORM to 100 * 60)).norm)
        assertNull(MonthHours("2030-09", emptyList()).left)
    }

    /** Праздник 4 ноября по Чите — с 18:00 третьего до 18:00 четвёртого по Москве. */
    @Test
    fun holidayByLocalTime() {
        fun holiday(e: RouteEntry) = MonthHours("2026-11", listOf(e)).value(HourKind.HOLIDAY)
        assertEquals(2 * 60, holiday(trip(11, 3, "10:00", "20:00")))
        assertEquals(8 * 60, holiday(trip(11, 4, "10:00", "20:00")))
        assertEquals(0, holiday(trip(11, 5, "10:00", "20:00")))
        assertEquals(5 * 60, MonthHours("2026-11", listOf(trip(11, 4, "10:00", "20:00")), mapOf(HourKind.HOLIDAY to 300)).value(HourKind.HOLIDAY))
    }

    @Test
    fun calendarFromInternet() {
        val days = listOf("1,2,3,4,5,6,7,8,9,10,16,17,23,24,30,31", "6,7,13,14,20*,21,22+,23,27,28") + List(10) { "6,7,13,14,20,21,27,28" }
        val json = """{"year":2027,"months":[${days.withIndex().joinToString(",") { """{"month":${it.index + 1},"days":"${it.value}"}""" }}],"transitions":[]}"""
        val hours = MonthNorm.parse(json, 2027)!!
        assertEquals(listOf(120, 151, 184), hours.take(3))
        assertNull(MonthNorm.parse(json, 2028))
        assertNull(MonthNorm.parse("<html>", 2027))
        // Год в сумме — 1972 часа и в 2026, и в 2027.
        for (year in 2026..2027) assertEquals(1972, (1..12).sumOf { MonthNorm.minutes("%d-%02d".format(year, it))!! } / 60)
    }

    @Test
    fun restAfterEachTrip() {
        val there = trip(9, 1, "12:40", "21:20")
        val back = trip(9, 2, "02:40", "15:40", "Карымская", "Чита 1")
        val (first, last) = MonthSummary(listOf(there, back), "2026-09", table).legs.map { leg -> RestReport.card(leg).lines.associate { it.label to it.value } }
        assertEquals("4:20, до 02.09 01:40", first["Отдых 50 %"])
        assertEquals("8:40, до 02.09 06:00", first["Отдых 100 %"])
        assertEquals("5:20 — норма", first["Фактически"])
        assertEquals("5:20", last["В обороте"])
        assertEquals("51:13, до 04.09 18:53", last["2,61 без выходного"])
        assertEquals("16:00, до 03.09 07:40", last["Минимальный"])
        assertEquals(180, RestReport.half(5 * 60 + 59))
        assertEquals(180, RestReport.half(6 * 60))
        assertEquals(180, RestReport.full(60))
    }

    @Test
    fun shortestRestAfterTwoNights() {
        fun shortest(end: String) = MonthSummary(listOf(trip(9, 22, "08:40", "09:00"), trip(9, 24, "05:35", end, "Карымская", "Чита 1")), "2026-09", table)
            .legs.last().let { leg -> RestReport.card(leg).lines.first { it.label == "Минимальный" }.value }
        // До 23:00 всего шесть часов — действуют шестнадцать.
        assertEquals("16:00, до 25.09 09:00", shortest("17:00"))
        assertEquals("17:00, до 24.09 23:00", shortest("06:00"))
        assertEquals("28:00, до 25.09 23:00", shortest("19:00"))
    }

    @Test
    fun nightCountsEvenByOneMinute() {
        fun shortest(start: String, end: String) = MonthSummary(listOf(trip(9, 22, start, "23:50"), trip(9, 23, "05:35", end, "Карымская", "Чита 1")), "2026-09", table)
            .legs.last().let { leg -> RestReport.card(leg).lines.associate { it.label to it.value } }.let { it["Ночей"] to it["Минимальный"] }
        assertEquals("2" to "28:59, до 24.09 23:00", shortest("22:59", "18:01"))
        assertEquals("1" to "16:00, до 24.09 10:01", shortest("23:00", "18:01"))
        assertEquals("2" to "29:00, до 24.09 23:00", shortest("22:59", "18:00"))
        assertEquals("1" to "16:00, до 24.09 09:59", shortest("22:59", "17:59"))
    }

    @Test
    fun durationByVoice() {
        assertEquals("36" to "20", VoiceNumber.duration("тридцать шесть часов двадцать минут"))
        assertEquals("1" to "05", VoiceNumber.duration("час пять"))
        assertEquals("0" to "40", VoiceNumber.duration("сорок минут"))
        assertEquals("120" to "00", VoiceNumber.duration("сто двадцать"))
        assertNull(VoiceNumber.duration("погода"))
    }
}
