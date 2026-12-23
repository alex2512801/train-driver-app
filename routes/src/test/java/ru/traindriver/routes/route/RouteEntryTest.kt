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
            stops = listOf(Stop("Хилок", "01:00", "01:20", "нет", "01:05", "01:10", true)),
            tractionMetersOk = false, regenMetersOk = false, metersInHundredths = false, branch = "Юг",
            speedRestrictions = listOf(SpeedRestriction("6221", "60")),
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
        assertTrue(text.contains("Тяга 1: принято 100, сдано 350; сожгли 2,50"))
        assertTrue(text.contains("Тяга 2: принято 900, сдано 20; ошибка: сдано меньше принятого"))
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

    // Показания и итоги — поездки 1 и 2 из маршрутного листа машиниста.
    @Test
    fun energyMatchesWorkbook() {
        fun m(a: Long, b: Long) = EnergyMeter("$a", "$b")
        assertEquals("тяга 55,78 − рекуперация 0,00 = 55,78", EnergyCheck.total(
            listOf(m(9027702, 9029590), m(8906268, 8908033), m(8970800, 8972725), EnergyMeter()),
            listOf(m(947768, 947768), m(866659, 866659), m(941721, 941721), EnergyMeter())))
        assertEquals("тяга 19,49 − рекуперация 0,52 = 18,97", EnergyCheck.total(
            listOf(m(4806803, 4807573), m(4745253, 4745990), m(4819105, 4819547)),
            listOf(m(488601, 488624), m(501569, 501593), m(499620, 499625))))
        assertNull(EnergyCheck.total(listOf(m(10, 9)), emptyList()))
    }

    @Test
    fun meterRules() {
        assertEquals("не крутит — счётчик неисправен", EnergyCheck.note(EnergyMeter("100", "100"), true))
        assertEquals("рекуперации не было", EnergyCheck.note(EnergyMeter("100", "100"), false))
        assertTrue(EnergyMeter("100", "99").isWrong)
        assertEquals("", EnergyCheck.note(EnergyMeter("100", ""), true))
        assertEquals("сожгли 0,05", EnergyCheck.note(EnergyMeter("9999999995", "10000000000"), true))
    }

    @Test
    fun unselectedSeriesStaysEmpty() {
        assertEquals("", LocomotiveTable.selectedSeries(LocomotiveTable.NOT_SELECTED))
        assertEquals("ВЛ85", LocomotiveTable.selectedSeries("ВЛ85"))
    }
}
