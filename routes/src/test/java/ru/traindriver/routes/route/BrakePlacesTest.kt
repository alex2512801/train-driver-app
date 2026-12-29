package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class BrakePlacesTest {
    private fun trip(from: String, to: String, branch: String = "", tests: List<BrakeTest> = emptyList()) =
        RouteEntry(id = 1, dateMillis = 1, fromStation = from, toStation = to, branch = branch, brakeTests = tests)
    private fun first(from: String, to: String, branch: String = "") = BrakePlace.first(BrakePlace.FIRST, trip(from, to, branch))?.km

    @Test
    fun firstAfterDeparture() {
        assertEquals(listOf("6209", "6209", "6464"), listOf("Чита 1" to "Карымская", "Чита 1" to "Шилка", "Шилка" to "Чернышевск").map { first(it.first, it.second) })
        assertEquals(listOf("6424", "6390", "6271", "6271"), listOf("Шилка" to "Чита 1", "Солнцевая" to "Чита 1", "Карымская" to "Чита 1", "Карымская" to "6250").map { first(it.first, it.second) })
        // С километра — ближайшая впереди.
        assertEquals("6250", first("6230", "Карымская"))
        // Для Чернышевска места ещё нет: далёкое не подставляется. На юге восточное тоже.
        assertEquals(listOf(null, null, null), listOf(first("Чернышевск", "Чита 1"), first("Карымская", "Чернышевск"), first("6400", "6300", LineStations.BRANCH_SOUTH)))
        assertEquals("6390", first("6400", "6300", LineStations.BRANCH_EAST))
        assertEquals(null, first("Чита 1", ""))
    }

    @Test
    fun ownTestsStay() {
        fun fill(old: RouteEntry, new: RouteEntry) = BrakePlace.fill(BrakePlace.FIRST, old, new).brakeTests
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
}
