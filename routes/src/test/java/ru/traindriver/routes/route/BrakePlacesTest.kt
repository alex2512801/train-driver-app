package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class BrakePlacesTest {
    private val places = BrakePlace.parse(java.io.File("src/main/assets/brake_places.csv").readText())
    private fun trip(from: String, to: String, branch: String = "", tests: List<BrakeTest> = emptyList()) =
        RouteEntry(id = 1, dateMillis = 1, fromStation = from, toStation = to, branch = branch, brakeTests = tests)
    private fun first(from: String, to: String, branch: String = "") = BrakePlace.first(places, trip(from, to, branch))?.km

    @Test
    fun firstAfterDeparture() {
        assertEquals(listOf("6209", "6209", "6464"), listOf("Чита 1" to "Карымская", "Чита 1" to "Шилка", "Шилка" to "Чернышевск").map { first(it.first, it.second) })
        assertEquals(listOf("6424", "6390", "6271", "6271"), listOf("Шилка" to "Чита 1", "Солнцевая" to "Чита 1", "Карымская" to "Чита 1", "Карымская" to "6250").map { first(it.first, it.second) })
        // С километра — ближайшая впереди.
        assertEquals("6250", first("6230", "Карымская"))
        // Место для сдвоенного само не вписывается, поэтому из Чернышевска — следующее обычное.
        assertEquals("6516", first("Чернышевск", "Чита 1"))
        assertEquals(listOf("6317", "6305"), listOf("Чернышевск", "Борзя").map { first("Карымская", it) })
        assertEquals(listOf("6390", "6389"), listOf(first("6400", "6300", LineStations.BRANCH_EAST), first("6400", "6300", LineStations.BRANCH_SOUTH)))
        assertEquals(listOf("6142", "5910"), listOf("Чита 1", "Хилок").map { first(it, "П-Завод") })
        assertEquals(null, first("Чита 1", ""))
    }

    @Test
    fun ownTestsStay() {
        fun fill(old: RouteEntry, new: RouteEntry) = BrakePlace.fill(places, old, new).brakeTests
        val chita = listOf(BrakeTest("6209", "8", "60"))
        assertEquals(chita, fill(trip("", ""), trip("Чита 1", "Шилка")))
        // Подставленное меняется вместе с направлением, исправленное руками — нет.
        assertEquals(listOf(BrakeTest("6424", "6", "60")), fill(trip("Чита 1", "Шилка"), trip("Шилка", "Чита 1", tests = chita)))
        val own = listOf(BrakeTest("6209", "8", "50"))
        assertEquals(own, fill(trip("Чита 1", "Шилка"), trip("Шилка", "Чита 1", tests = own)))
        // Удалённое не возвращается, пока направление то же.
        assertEquals(emptyList<BrakeTest>(), fill(trip("Чита 1", "Шилка"), trip("Чита 1", "Шилка")))
        assertEquals(emptyList<BrakeTest>(), fill(trip("Чита 1", "Шилка"), trip("Чита 1", "", tests = chita)))
    }

    @Test
    fun table() {
        assertEquals(77, places.size)
        assertEquals(7, places.count { it.doubled })
        // Километр лежит на своём перегоне и в нужную сторону: опечатка в таблице была бы видна.
        val wrong = places.filter { place ->
            val ends = LineStations.section(place.section.replace(Regex("Разъезд №"), "Раз-д ").replace(Regex("Ясногорск(?=-|$)"), "Ясногорск-Забайкальский"))
            ends == null || (LineStations.kmOf(ends.first)!! < LineStations.kmOf(ends.second)!!) != place.even ||
                place.km.toInt() !in listOf(ends.first, ends.second).map { LineStations.kmOf(it)!! }.sorted().let { it[0] - 1..it[1] + 1 }
        }
        // Два места лежат за своей станцией — так в таблице машиниста.
        assertEquals(listOf("Чернышевск-Укурей 6561", "Хохотуй-Новопавловка 5854"), wrong.map { "${it.section} ${it.km}" })
        assertEquals(mapOf("55/60" to "60", "гл. 45/50 бок. 40" to "50", "45/50 55/60 65/70" to ""), places.filter { it.table in setOf("55/60", "гл. 45/50 бок. 40", "45/50 55/60 65/70") }.associate { it.table to it.speed })
        val way = BrakePlace.onTheWay(places, trip("Чернышевск", "Шилка"))!!
        assertEquals(listOf("6561 км 5 пк Чернышевск-Укурей (сдвоенный)", "6516 км 5 пк Куэнга-Приисковая", "6478 км 9 пк Приисковая-Холбон"), way.map { "${it.point} ${it.title}" })
    }
}
