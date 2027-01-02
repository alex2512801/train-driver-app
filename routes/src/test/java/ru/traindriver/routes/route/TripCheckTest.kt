package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.traindriver.routes.route.TripCheck.Section

class TripCheckTest {
    private val day = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 10)
    private val good = RouteEntry(
        id = 1, dateMillis = day, yavka = "20:00", sdachaFinal = "05:00", fromStation = "Чита 1", toStation = "Хилок", locoSeries = "3ЭС5К", locoNumber = "1614/1743", trainNumber = "2141",
        bruttoT = "1714", axles = "284", condLength = "71", assistantDriver = "Пробный П. П.", tractionMeters = listOf(EnergyMeter("100", "200"), EnergyMeter(), EnergyMeter()),
        stops = listOf(Stop("Чита 1", departure = "21:10"), Stop("Могзон", "23:50", "00:20"), Stop("Хилок", "03:30"))
    )

    private fun texts(e: RouteEntry) = TripCheck.problems(e).map { it.text }

    @Test fun goodTrip() {
        assertEquals(emptyList<String>(), texts(good))
        assertEquals(setOf(Section.TIME, Section.TRAIN, Section.ENERGY, Section.JOURNEY, Section.PRINT), TripCheck.filled(good))
        // Порожний поезд: нетто нет, и это не пропуск. Электровоз резервом — без состава.
        assertEquals(emptyList<String>(), texts(good.copy(trainNumber = "4001", bruttoT = "", axles = "", condLength = "")))
    }

    @Test fun missing() {
        val empty = RouteEntry(id = 1, dateMillis = day)
        assertEquals(emptySet<Section>(), TripCheck.filled(empty))
        assertEquals(listOf("Не вписано: явка, сдача, откуда, куда", "Не вписано: серия электровоза, номер электровоза, номер поезда, вес брутто, оси, условная длина",
            "Не вписаны счётчики тяги", "Не вписано следование", "Не вписан помощник"), texts(empty))
        assertEquals(listOf("Не вписано: сдача"), texts(good.copy(sdachaFinal = "")))
        assertEquals(emptyList<String>(), texts(good.copy(tractionMeters = emptyList(), tractionMetersOk = false)))
    }

    @Test fun meters() {
        fun meter(from: String, to: String) = texts(good.copy(tractionMeters = listOf(EnergyMeter(from, to))))
        assertEquals(listOf("Тяга 1: сдано 100 меньше, чем принято 200"), meter("200", "100"))
        assertEquals(listOf("Тяга 1: не вписано, сколько сдано"), meter("200", ""))
        assertEquals(listOf("Тяга 1: не вписано, сколько принято"), meter("", "200"))
        assertEquals(listOf("Рекуперация 2: не вписано, сколько сдано"), texts(good.copy(regenMeters = listOf(EnergyMeter(), EnergyMeter("5")))))
    }

    @Test fun journey() {
        fun stops(vararg middle: Stop) = texts(good.copy(stops = listOf(good.stops.first()) + middle + good.stops.last()))
        assertEquals(listOf("Могзон: отправление 23:40 раньше прибытия 23:50"), stops(Stop("Могзон", "23:50", "23:40")))
        assertEquals(listOf("Сохондо: 22:00 — раньше, чем на прошлой остановке"), stops(Stop("Могзон", "23:50", "00:20"), Stop("Сохондо", "22:00", "22:10")))
        assertEquals(listOf("Могзон: 12:00 — не между явкой и сдачей"), stops(Stop("Могзон", "12:00", "12:10")))
        assertEquals(listOf("Могзон: нет отправления"), stops(Stop("Могзон", "23:50")))
        assertEquals(listOf("Могзон: нет времени"), stops(Stop("Могзон")))
        assertEquals(emptyList<String>(), stops(Stop("Могзон", note = "2 путь")))
    }

    @Test fun rideOnly() {
        val ride = RouteEntry(id = 1, dateMillis = day, passengerTrips = listOf(PassengerTrip(yavka = "08:00", sdacha = "12:00", from = "Хилок", to = "Чита 1")))
        assertEquals(emptyList<String>(), texts(ride))
        assertEquals(setOf(Section.PASSENGER), TripCheck.filled(ride))
        assertEquals(listOf("Пассажиром, не вписано: сдача, куда"), texts(ride.copy(passengerTrips = listOf(ride.passengerTrips[0].copy(sdacha = "", to = "")))))
    }

    @Test fun certificateAxles() {
        val rows = listOf(BrakeShoeRow("x", "3.5", "280"))
        assertEquals(listOf("В справке ВУ-45 осей 280, а в поезде 284"), texts(good.copy(brakeShoeRows = rows)))
        assertTrue(Section.BRAKES in TripCheck.filled(good.copy(brakeShoeRows = rows, axles = "280")))
    }

    @Test fun search() {
        val other = good.copy(id = 2, dateMillis = MoscowTime.shiftDays(day, 5), trainNumber = "3141", locoNumber = "100", fromStation = "Хилок", toStation = "Чита 1", stops = emptyList(), assistantDriver = "Берёзов А. А.")
        fun find(query: String) = TripSearch.find(listOf(good, other), query).map { it.id }
        assertEquals(listOf(1L), find("21"))
        assertEquals(emptyList<Long>(), find("141"))
        assertEquals(listOf(1L), find("1743"))
        assertEquals(listOf(2L), find("березов"))
        assertEquals(listOf(1L), find("МОГЗ"))
        assertEquals(listOf(2L, 1L), find("хилок"))
        assertEquals(listOf(2L), find("хилок 100"))
        assertEquals(listOf(1L), find("10.09"))
        assertEquals(emptyList<Long>(), find("  "))
    }

    @Test fun restSignal() {
        fun signal(vararg routes: RouteEntry) = RestReport.signal(routes.toList())?.let { MonthSummary.dayAndTime(it.at) to MonthSummary.dayAndTime(it.end) }
        // 20:00-05:00 — девять часов, отдых до 14:00.
        assertEquals("11.09 13:40" to "11.09 14:00", signal(good))
        // Короткая поездка: отдых не меньше трёх часов.
        assertEquals("10.09 23:40" to "11.09 00:00", signal(good.copy(sdachaFinal = "21:00")))
        assertNull(signal(good.copy(toStation = "Чита 1")))
        assertNull(signal(good.copy(atHome = true)))
        assertNull(signal(good.copy(sdachaFinal = "")))
        val next = good.copy(id = 2, dateMillis = MoscowTime.shiftDays(day, 1), yavka = "14:00", sdachaFinal = "", toStation = "Карымская")
        assertNull(signal(good, next))
        // Маршрут заведён заранее, явки в нём ещё нет.
        assertEquals("11.09 13:40" to "11.09 14:00", signal(good, next.copy(yavka = "")))
        // После поездки пассажиром отдых считается от её сдачи.
        assertEquals("11.09 17:40" to "11.09 18:00", signal(good.copy(passengerTrips = listOf(PassengerTrip(yavka = "05:00", sdacha = "07:00", from = "Хилок", to = "Могзон")))))
    }
}
