package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Поездки сентября 2026 из маршрутного листа. Норма в самом листе другая: его формула берёт
 *  соседний столбец таблицы норм (вместо "без РТ" — "РТ", вместо "РТ" — соседний участок). */
class EnergyNormTest {

    private val table = EnergyNormTable.parse(File("src/main/assets/energy_norms.csv").readText())

    private fun trip(from: String, to: String, series: String, brutto: Int, axles: Int, traction: Long, regen: Long) = RouteEntry(
        id = 1, dateMillis = 1_788_220_800_000, fromStation = from, toStation = to, locoSeries = series,
        bruttoT = "$brutto", axles = "$axles",
        tractionMeters = listOf(EnergyMeter("0", "$traction")), regenMeters = listOf(EnergyMeter("0", "$regen"))
    )

    private fun first() = trip("Чита 1", "Карымская", "3ЭС5К", 7065, 324, 5578, 0).copy(
        stops = listOf(
            Stop("Чита 1", "", "14:24"), Stop("Чита 2", "14:42", "14:52"), Stop("6234", "16:04", "16:46"),
            Stop("вх. Маккавеево", "17:19", "17:26"), Stop("Маккавеево", "17:35", "17:44"), Stop("6257", "17:51", "18:16"),
            Stop("Дарасун", "18:33", "18:41"), Stop("6276", "19:04", "19:22"), Stop("6286", "19:37", "19:43"),
            Stop("Карымская", "20:03", "", "", true)
        ),
        maneuvers = listOf(Maneuver("20:03", "20:24")),
        speedRestrictions = listOf("Антипиха", "6221", "6229", "Туринская").map { SpeedRestriction(it, "60") }
    )

    @Test
    fun wholeTripMatchesWorkbookParts() {
        val result = EnergyNorm.calculate(first(), table)
        val parts = result.parts.map { it.second }
        assertEquals(68.55 * 100 * 7065 / 1e6, parts[0], 1e-9)
        assertEquals(0.60, parts[1], 1e-9)
        assertEquals(0.15, parts[2], 1e-9)
        assertEquals(0.175, parts[3], 1e-9)
        assertEquals(5.6, parts[4], 1e-9)
        assertEquals(0.625, parts[5], 1e-9)
        assertEquals(55.580575, result.norm!!, 1e-6)
        assertEquals(-0.199425, result.saving!!, 1e-6)
        assertEquals(28.03738317757009, TripTime.technicalSpeed(first())!!, 1e-9)
    }

    @Test
    fun coefficientsForOtherTrips() {
        fun base(e: RouteEntry) = EnergyNorm.calculate(e, table).parts[0].second
        assertEquals(63.0, table.coefficient("3ЭС5К", 25, 31, true)!!, 1e-9)
        assertEquals(48.0, table.coefficient("3ЭС5К", 25, 33, true)!!, 1e-9)
        assertEquals(129.95, table.coefficient("3ЭС5К", 10, 30, true)!!, 1e-9)
        assertEquals(86.37, table.coefficient("ВЛ80с (1,5)", 15, 31, true)!!, 1e-9)
        assertEquals(48.0 * 250 * 7000 / 1e6, base(trip("Чита-1", "Шилка", "3ЭС5К", 7000, 280, 9231, 1118)), 1e-9)
    }

    @Test
    fun everyNamedSectionIsFound() {
        EnergySection.NAMES.forEachIndexed { i, name ->
            val (from, to) = name.split(" - ").map { if (it == "ПЗВ") "П-Завод" else it }
            val branch = LineStations.branchOf(from) ?: LineStations.branchOf(to)
            assertEquals(name, i + 1, EnergySection.find(LineStations.kmOf(from)!!, LineStations.kmOf(to)!!, branch))
        }
    }

    @Test
    fun faultyMetersAndMissingData() {
        val e = trip("Чита 1", "Карымская", "3ЭС5К", 7065, 324, 5578, 300)
        val noRegen = EnergyNorm.calculate(e.copy(regenMetersOk = false), table)
        assertEquals(55.78, noRegen.fact!!, 1e-9)
        assertTrue(noRegen.parts[0].first.contains("без РТ"))
        assertNull(EnergyNorm.calculate(e.copy(tractionMetersOk = false), table).saving)
        assertNull(EnergyNorm.calculate(e.copy(tractionMeters = listOf(EnergyMeter("9", "1"))), table).fact)
        assertEquals("не указан вес брутто", EnergyNorm.calculate(e.copy(bruttoT = ""), table).problem)
        assertNotNull(EnergyNorm.calculate(e.copy(axles = "200"), table).problem)
        assertNotNull(EnergyNorm.calculate(e.copy(byStations = false, fromKm = "6195", toKm = "6400"), table).problem)
        assertNull(EnergyNorm.calculate(e.copy(byStations = false, fromKm = "6195", toKm = "6400", branch = "Юг"), table).problem)
        assertEquals(7.5, EnergyNorm.calculate(e.copy(trainNumber = "4301"), table).norm!!, 1e-9)
    }

    @Test
    fun hoursLikeInWorkbook() {
        val e = first().copy(yavka = "12:40", sdachaFinal = "21:20", trainNumber = "9622", condLength = "77")
        assertEquals(5 * 60 + 20, TripTime.nightMinutes(e))
        assertEquals(6 * 60 + 10, TripTime.nightMinutes(e.copy(yavka = "17:30", sdachaFinal = "23:40")))
        assertEquals(2 * 60 + 5, TripTime.nightMinutes(e.copy(yavka = "21:55", sdachaFinal = "05:35")))
        assertTrue(TripTime.isHeavyOrLong(e))
        assertEquals(TripTime.Shoulder.OVER_250, TripTime.shoulder(e.copy(toStation = "Шилка")))
        assertNull(TripTime.shoulder(e))
        assertEquals(176 * 60, MonthNorm.minutes(e.dateMillis))
        assertEquals("Кручина", LineStations.stationBehind(6234, true, null))
        assertEquals("Новая", LineStations.stationBehind(6234, false, null))
    }
}
