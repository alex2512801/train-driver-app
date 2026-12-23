package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteEntryTest {

    private fun entry() = RouteEntry(id = 1, dateMillis = 1_766_000_000_000)

    @Test
    fun workTimeCrossesMidnight() {
        assertEquals(10 * 60 + 35, entry().copy(yavka = "20:15", sdachaFinal = "06:50").workMinutes())
        assertEquals("10:35", WorkTime.format(635))
        assertEquals("0:05", WorkTime.format(5))
    }

    @Test
    fun workTimeIsUnknownWithoutBothMarks() {
        assertNull(entry().copy(yavka = "20:15").workMinutes())
        assertNull(WorkTime.between("25:00", "06:00"))
    }

    @Test
    fun passengerTimeCountsOnlyWhenEnabled() {
        val e = entry().copy(passYavka = "08:00", passSdacha = "12:30")
        assertNull(e.passengerMinutes())
        assertEquals(270, e.copy(passengerLeg = true).passengerMinutes())
    }

    @Test
    fun jsonKeepsEveryField() {
        val e = entry().copy(
            routeNumber = "12", yavka = "20:15", sdachaFinal = "06:50", locoSeries = "3ЭС5К",
            temperatureC = "-30", cardNumber = "7",
            receiverRole = "ТЧЭ-5", receiverName = "Петров", certificatePassed = true, direction = Direction.ODD, byStations = false,
            tractionMeters = List(4) { EnergyMeter("$it", "1$it") },
            stops = listOf(Stop("Хилок", "01:00", "01:20", "нет", "01:05", "01:10")),
            tractionLegs = listOf(TractionLeg(TractionLeg.KIND_TOLKACH, "А", "Б", listOf(TractionLocomotive("ВЛ85", "9")))),
            orders = listOf(OrderItem("5", "проезд", listOf("Первый", "Второй"))),
            brakeTests = listOf(BrakeTest("6290", "7", "60")), passengerLeg = true
        )
        assertEquals(e, RoutesStore.fromJson(RoutesStore.toJson(e)))
    }

    @Test
    fun printoutHasTimesAndMeters() {
        val text = entry().copy(
            yavka = "20:15", sdachaFinal = "06:50",
            tractionMeters = listOf(EnergyMeter("100", "350"), EnergyMeter("900", "20"), EnergyMeter(), EnergyMeter())
        ).printoutHeader("", "", "")
        assertTrue(text.contains("Рабочее время: 10:35"))
        assertTrue(text.contains("Тяга 1: принято 100, сдано 350; разница 250"))
        assertTrue(text.contains("Тяга 2: принято 900, сдано 20\n"))
        assertFalse(text.contains("Тяга 3"))
        assertFalse(text.contains("Рекуперация"))
    }

    @Test
    fun certificateGoesToReceiverNotToThoseWhoHandedOver() {
        val e = entry().copy(
            trainNumber = "9630", handoverRole = "ТЧЭ-3", handoverName = "Сидоров",
            receiverRole = "ТЧЭ-5", receiverName = "Петров", certificatePassed = true
        )
        assertTrue(e.printoutHeader("", "", "").contains("передал маш. ТЧЭ-5 Петров"))
        assertTrue(e.copy(receiverRole = "прогр.").printoutHeader("", "", "").contains("передал прогр. Петров"))
        val notPassed = e.copy(certificatePassed = false).printoutHeader("", "", "")
        assertFalse(notPassed.contains("Справку"))
        assertTrue(notPassed.contains("Принял: ТЧЭ-5 Петров"))
    }

    @Test
    fun unselectedSeriesStaysEmpty() {
        assertEquals("", LocomotiveTable.selectedSeries(LocomotiveTable.NOT_SELECTED))
        assertEquals("ВЛ85", LocomotiveTable.selectedSeries("ВЛ85"))
    }
}
