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
        assertEquals("6516", first("Чернышевск", "Чита 1"))
        assertEquals(listOf("6317", "6305"), listOf("Чернышевск", "Борзя").map { first("Карымская", it) })
        assertEquals(listOf("6390", "6389"), listOf(first("6400", "6300", LineStations.BRANCH_EAST), first("6400", "6300", LineStations.BRANCH_SOUTH)))
        assertEquals(listOf("6142", "5910"), listOf("Чита 1", "Хилок").map { first(it, "П-Завод") })
        assertEquals(null, first("Чита 1", ""))
    }

    @Test
    fun ownTestsStay() {
        fun fill(old: RouteEntry, new: RouteEntry) = BrakePlace.fill(places, old, new).brakeTests
        val chita = listOf(BrakeTest("6209", "8", "55/60"))
        assertEquals(chita, fill(trip("", ""), trip("Чита 1", "Шилка")))
        // Подставленное меняется вместе с направлением, исправленное руками — нет.
        assertEquals(listOf(BrakeTest("6424", "6", "55/60")), fill(trip("Чита 1", "Шилка"), trip("Шилка", "Чита 1", tests = chita)))
        val own = listOf(BrakeTest("6209", "8", "50"))
        assertEquals(own, fill(trip("Чита 1", "Шилка"), trip("Шилка", "Чита 1", tests = own)))
        // Удалённое не возвращается, пока направление то же.
        assertEquals(emptyList<BrakeTest>(), fill(trip("Чита 1", "Шилка"), trip("Чита 1", "Шилка")))
        assertEquals(emptyList<BrakeTest>(), fill(trip("Чита 1", "Шилка"), trip("Чита 1", "", tests = chita)))
    }

    @Test
    fun table() {
        assertEquals(70, places.size)
        // Километр лежит на своём перегоне и в нужную сторону: опечатка в таблице была бы видна.
        val wrong = places.filter { place ->
            val ends = LineStations.section(place.section.replace(Regex("Разъезд №"), "Раз-д ").replace(Regex("Ясногорск(?=-|$)"), "Ясногорск-Забайкальский"))
            ends == null || (LineStations.kmOf(ends.first)!! < LineStations.kmOf(ends.second)!!) != place.even ||
                place.km.toInt() !in listOf(ends.first, ends.second).map { LineStations.kmOf(it)!! }.sorted().let { it[0] - 1..it[1] + 1 }
        }
        // Одно место лежит за своей станцией — так в таблице машиниста.
        assertEquals(listOf("Хохотуй-Новопавловка 5854"), wrong.map { "${it.section} ${it.km}" })
        val several = places.filter { it.speed.isEmpty() }
        assertEquals(listOf("45/50 55/60 65/70", "гл. 45/50 бок. 40", "гл. 55/60 бок. 35/40"), several.map { it.table })
        assertEquals(listOf(listOf("45/50" to "45/50", "55/60" to "55/60", "65/70" to "65/70"), listOf("гл. 45/50" to "45/50", "бок. 40" to "40"), listOf("гл. 55/60" to "55/60", "бок. 35/40" to "35/40")), several.map { it.choices() })
        val way = BrakePlace.onTheWay(places, trip("Чернышевск", "Шилка"))!!
        assertEquals(listOf("6516 км 5 пк Куэнга-Приисковая 55/60", "6478 км 9 пк Приисковая-Холбон 55/60"), way.map { "${it.point} ${it.section} ${it.speeds}" })
        assertEquals(listOf("5", "55", "55/6", "55/60", "100"), listOf("5", "55", "556", "5560", "100").map { KeypadInput.range(it) })
        val cells = RouteWorkbook.cells(trip("Чита 1", "Шилка", tests = listOf(places.first().test())))
        assertEquals(CellValue.Text("55/60"), cells["Y36"])
        assertEquals(places.first().test(), RouteWorkbookReader.entry(cells.mapValues { (_, v) -> if (v is CellValue.Styled) v.value else v }, 1, 1_788_220_800_000L).brakeTests.first())
    }
}
