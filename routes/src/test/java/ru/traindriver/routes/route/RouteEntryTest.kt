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
    fun passengerTimeIsSumOfTrips() {
        assertNull(entry().passengerMinutes())
        val trips = listOf(PassengerTrip(yavka = "08:00", sdacha = "12:30"), PassengerTrip(yavka = "23:30", sdacha = "00:15"), PassengerTrip(from = "Хилок"))
        assertEquals(270 + 45, entry().copy(passengerTrips = trips).passengerMinutes())
    }

    @Test
    fun recordsOfOlderVersionsAreRead() {
        val old = org.json.JSONObject(
            """{"id":1,"dateMillis":2,"passengerLeg":true,"passYavka":"08:00","passSdacha":"12:30","passVehicle":"Поезд","passTrainNumber":"70",
            "passOtpravlenie":"09:00","passPribytie":"12:00","tractionMeters":[{"p":"1","s":"2"},{},{},{}],
            "stops":[{"place":"Хилок","maneuverStart":"10:00","maneuverEnd":"10:20"},{"place":"Бада"}]}"""
        )
        val e = RoutesStore.fromJson(old)
        assertEquals(listOf(PassengerTrip("", "08:00", "12:30", "Поезд", "70", "09:00", "12:00")), e.passengerTrips)
        assertEquals(listOf(Maneuver("10:00", "10:20")), e.maneuvers)
        assertEquals(3, e.tractionMeters.size)
        assertEquals(emptyList<PassengerTrip>(), RoutesStore.fromJson(org.json.JSONObject("""{"id":1,"passYavka":"08:00"}""")).passengerTrips)
    }

    // Поезда из маршрутного листа: 1, 2, 10 и 17.
    @Test
    fun brakesMatchWorkbook() {
        fun train(series: String, number: String, netto: String, brutto: String, axles: String, vararg shoes: Pair<String, String>) = entry().copy(
            locoSeries = series, locoNumber = number, nettoT = netto, bruttoT = brutto, axles = axles,
            brakeShoeRows = shoes.map { BrakeShoeRow("", it.first, it.second) }
        )
        fun marked(e: RouteEntry) = e.requiredForces().filter { it.marked }.map { it.coefficient }
        val first = train("3ЭС5К", "1505", "4989", "7065", "324", "8.5" to "324")
        assertEquals(2754.0, first.brakeShoeTotals().totalForce, 1e-9)
        assertEquals(0.0, first.brakeShoeTotals().axlesMismatch!!, 1e-9)
        assertEquals(listOf(0.33), marked(first))
        assertEquals(2331.45, first.requiredForces()[2].force, 1e-6)
        assertEquals("7065 Х 0,3 ÷ 100 = 22", first.brakeCalc(mountain = false))
        assertEquals("7065 Х 0,6 ÷ 100 = 43", first.brakeCalc(mountain = true))
        assertEquals("1356 Х 1,6 ÷ 100 = 22", train("", "", "", "1356", "182").brakeCalc(mountain = true))
        assertEquals("7000 Х 0,3 ÷ 100 = 21", train("", "", "", "7000", "280").brakeCalc(mountain = false))
        assertEquals(56.52, first.requiredHandAxles(mountain = false)!!, 1e-9)
        assertEquals(113.04, first.requiredHandAxles(mountain = true)!!, 1e-9)
        assertEquals(listOf(0.55), marked(train("3ЭС5К", "", "", "1356", "182", "3.5" to "182")))
        assertEquals(listOf(0.3), marked(train("", "", "5000", "7000", "280", "8" to "265")))
        assertEquals(1300.0 + 288, train("ВЛ85", "92", "", "1300", "100").weightForBrakes()!!, 1e-9)
        assertEquals(1300.0 + 276, train("ВЛ85", "93", "", "1300", "100").weightForBrakes()!!, 1e-9)
        assertNull(first.brakedAxlesInLongTrain())
        assertEquals(400 - 24 * 4, first.copy(axles = "400").brakedAxlesInLongTrain())
        assertEquals(62.5, BrakeShoeRow("", "12,5", "5").coefficientValue()!! * 5, 1e-9)
    }

    @Test
    fun personNames() {
        fun check(raw: String, expected: String) = assertEquals(expected, PersonName.format(raw))
        check("ИВАНОВ И.И.", "Иванов И. И.")
        check("иванов ии", "Иванов И. И.")
        check("Иванов И. И.", "Иванов И. И.")
        check("петров-водкин к", "Петров-Водкин К.")
        check(" сидоров ", "Сидоров")
        check("", "")
    }

    @Test
    fun stopsBelongToPreviousStation() {
        fun even(place: String, branch: String? = null) = LineStations.previousStation(place, true, branch)
        assertEquals("Кручина", even("6234"))
        assertEquals("Новая", even("вх. Маккавеево"))
        assertEquals("Маккавеево", even("6257"))
        assertEquals("Туринская", even("6286"))
        assertNull(even("Дарасун"))
        assertNull(even("6400"))
        assertEquals("Ага", even("6400", "Юг"))
        assertEquals("Размахнино", even("6400", "Восток"))
        assertEquals("Дарасун", LineStations.previousStation("вх. Маккавеево", false, null))
        assertEquals("42 мин / 0:42", WorkTime.formatIdle(42))
        assertEquals("Чита 1", LineStations.NAMES.first())
        assertEquals(listOf("Чита 1", "Чита 2"), LineStations.search("чит"))
    }

    @Test
    fun jsonKeepsEveryField() {
        val e = entry().copy(
            routeNumber = "12", yavka = "20:15", sdachaFinal = "06:50", locoSeries = "3ЭС5К",
            temperatureC = "-30", cardNumber = "7",
            receiverRole = "ТЧЭ-5", receiverName = "Петров", certificatePassed = true, direction = Direction.ODD, byStations = false,
            tractionMeters = List(4) { EnergyMeter("$it", "1$it") },
            stops = listOf(Stop("Хилок", "01:00", "01:20", "нет", true)),
            tractionMetersOk = false, regenMetersOk = false, metersInHundredths = false, branch = "Юг",
            speedRestrictions = listOf(SpeedRestriction("6221", "60")),
            tractionLegs = listOf(TractionLeg(TractionLeg.KIND_TOLKACH, "А", "Б", listOf(TractionLocomotive("ВЛ85", "9")))),
            orders = listOf(OrderItem("5", "проезд", listOf("Первый", "Второй"))),
            brakeTests = listOf(BrakeTest("6290", "7", "60")), assistantBadge = "123", notes = "без РТ", maneuvers = listOf(Maneuver("01:05", "01:10")),
            passengerTrips = listOf(PassengerTrip("1", "08:00", "12:30", RouteEntry.VEHICLE_CAR, "70", "09:00", "12:00", "Хилок", "Чита 1"))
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
}
