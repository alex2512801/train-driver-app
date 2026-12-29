package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class WholeTripTest {
    private val noon = 1_788_220_800_000L
    private var id = 0L
    private fun leg(month: Int, day: Int, from: String, to: String, yavka: String = "08:00", sdacha: String = "14:00") =
        RouteEntry(id = ++id, dateMillis = MoscowTime.withDate(noon, 2026, month - 1, day), yavka = yavka, sdachaFinal = sdacha, fromStation = from, toStation = to)

    @Test
    fun tripLastsUntilTheHomeDepot() {
        val all = listOf(
            leg(9, 1, "Чита 1", "Карымская"), leg(9, 2, "Карымская", "Хилок"), leg(9, 3, "Хилок", "Чита 1"),
            leg(9, 5, "Чита 1", "Чита 1"),
            leg(9, 7, "Чита 1", "Шилка"), // возвращение не записано
            leg(9, 30, "Чита 1", "Хилок"), leg(10, 1, "Хилок", "Чита 1"),
            leg(10, 5, "Чита 1", "Шилка")
        )
        val trips = WholeTrip.split(all.reversed())
        assertEquals(listOf(3, 1, 1, 2, 1), trips.map { it.legs.size })
        assertEquals(listOf(true, true, true, true, false), trips.map { it.finished })
        fun count(folder: String) = WholeTrip.count(trips, folder, all.filter { MonthSplit.mainMonth(it).startsWith(folder) })
        assertEquals("Поездок: 3, направлений: 6\nЗакончилась позже: 1", count("2026-09"))
        assertEquals("Поездок: 1, направлений: 2\nЕщё не окончена: 1", count("2026-10"))
        assertEquals("Поездок: 4, направлений: 8\nЕщё не окончена: 1", count("2026"))
        assertEquals("Поездка 1\nВсего рабочее время: 18:00", trips[0].title(1, "2026-09"))
        assertEquals("Поездка 4, закончилась в следующем месяце\nВсего рабочее время: 12:00", trips[3].title(4, "2026-09"))
        assertEquals("Поездка 1, началась в прошлом месяце\nВсего рабочее время: 12:00", trips[3].title(1, "2026-10"))
        assertEquals("Поездка 2, ещё не окончена", trips[4].title(2, "2026-10"))
    }

    @Test
    fun hoursOfTheWholeTrip() {
        val there = leg(9, 1, "Чита 1", "Шилка")
        val on = leg(9, 2, "Шилка", "Чернышевск", "10:00", "18:00")
        val back = leg(9, 3, "Чернышевск", "Карымская", "09:00", "14:30").copy(passengerTrips = listOf(PassengerTrip(from = "Карымская", to = "Чита 1", yavka = "15:00", sdacha = "17:00")))
        fun lines(leg: RouteEntry, vararg all: RouteEntry) = WholeTrip.of(leg, all.toList()).hours().map { card -> card.title + card.lines.joinToString("") { ";${it.label}=${it.value}" } }
        assertEquals(listOf("Чита 1 – Шилка, 01.09;С поездом=6:00;Всего=6:00;Ночные=0:00;Свыше 250 км=6:00"), lines(there, there))
        assertEquals("За всю поездку, ещё не окончена;Направлений=2;С поездом=14:00;Пассажиром=0:00;Всего=14:00;Ночные=2:00", lines(on, there, on).first())
        val whole = lines(back, there, on, back, leg(9, 5, "Чита 1", "Шилка"))
        assertEquals(4, whole.size)
        assertEquals("За всю поездку;Направлений=3;С поездом=19:30;Пассажиром=2:00;Всего=21:30;Ночные=3:00", whole[0])
        assertEquals("3. Чернышевск – Карымская, 03.09;С поездом=5:30;Пассажиром Карымская – Чита 1=2:00;Всего=7:30;Ночные=1:00;Свыше 250 км=5:30", whole[3])
        assertEquals(true, lines(on, there, on.copy(sdachaFinal = "")).first().endsWith("Всего=6:00;Ночные=0:00;Без явки или сдачи, не посчитано=1"))
        // Проехал через Читу и отметил, что поездка не окончена.
        val through = leg(9, 4, "Карымская", "Чита 1")
        assertEquals(listOf(1, 1), WholeTrip.split(listOf(through, leg(9, 5, "Чита 1", "Хилок"))).map { it.legs.size })
        assertEquals(listOf(2), WholeTrip.split(listOf(through.copy(atHome = false), leg(9, 5, "Чита 1", "Хилок"))).map { it.legs.size })
    }

    @Test
    fun markByHandDecides() {
        val there = leg(9, 1, "Чита 1", "6250")
        assertEquals(listOf(false), WholeTrip.split(listOf(there)).map { it.finished })
        assertEquals(listOf(true), WholeTrip.split(listOf(there.copy(atHome = true))).map { it.finished })
    }
}
