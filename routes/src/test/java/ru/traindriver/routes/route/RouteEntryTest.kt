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
        assertEquals(350 - 21 * 4, first.copy(axles = "350").brakedAxlesInLongTrain())
        assertEquals(400 - 24 * 4, first.copy(axles = "400").brakedAxlesInLongTrain())
        assertEquals(62.5, BrakeShoeRow("", "12,5", "5").coefficientValue()!! * 5, 1e-9)
    }

    @Test
    fun kilometreAfterKarymskayaNeedsBranch() {
        val trip = entry().copy(fromStation = "Чита 1", toStation = "6386", branch = "", stops = emptyList(), speedRestrictions = emptyList())
        assertTrue(trip.needsBranchChoice())
        assertEquals(null, trip.lineBranch())
        assertEquals(true, trip.isEven())
        assertEquals("Остречная", LineStations.stationBehind(6386, true, trip.copy(branch = "Юг").lineBranch()))
        assertEquals("Зубарево", LineStations.stationBehind(6386, true, trip.copy(branch = "Восток").lineBranch()))
        assertEquals("Юг", trip.copy(branch = "Юг", stops = listOf(Stop("Шилка"))).lineBranch())
        assertEquals("Восток", trip.copy(toStation = "Чернышевск", branch = "Юг").lineBranch())
        assertTrue(!trip.copy(toStation = "6250").needsBranchChoice())
        assertTrue(trip.printoutHeader("", "", "").contains("Чита 1 - 6386;"))
    }

    @Test
    fun autopilotPercentIsFromSummedKilometres() {
        fun percent(vararg km: Pair<String, String>) = AutopilotTrip.percent(km.map { AutopilotTrip(it.first, it.second) })
        assertEquals(82, percent("96" to "79"))
        // 170 из 270 км; среднее из 50, 100 и 100 % было бы 83.
        assertEquals(63, percent("200" to "100", "50" to "50", "20" to "20"))
        assertEquals(74, percent("212" to "178", "49" to "15"))
        assertEquals(null, percent("0" to "0"))
        assertEquals(null, percent())
        assertEquals(null, percent("96" to "79", "40" to "45"))
    }

    // Вид — как в маршрутном листе (AG1 и AG13), данные вымышленные.
    @Test
    fun printoutLooksLikeWorkbook() {
        val e = entry().copy(
            dateMillis = MoscowTime.withDate(1_766_000_000_000, 2026, 8, 1), routeNumber = "555", yavka = "12:40", sdachaFinal = "21:20",
            fromStation = "Чита 1", toStation = "Карымская", temperatureC = "-30", locoSeries = "3ЭС5К", locoNumber = "1505", depotAssignment = "ТЧЭ-3",
            safetyDeviceType = "БИЛ-УТ", safetyDeviceNumber = "123", cassetteNumber = "456", cardNumber = "ЕС82", usavpNumber = "789",
            trainNumber = "9622", nettoT = "4989", bruttoT = "7065", axles = "324", condLength = "77",
            brakeShoeRows = listOf(BrakeShoeRow("", "8.5", "324")), certificatePassed = true, receiverRole = "ТЧЭ-5", receiverName = "Петров",
            handoverName = "Сидоров", brakeTests = listOf(BrakeTest("6209", "8", "60"), BrakeTest("6250", "5", "60")),
            assistantDriver = "Иванов И. И.", assistantBadge = "11", tractionMeters = listOf(EnergyMeter("100", "350")),
            orders = listOf(OrderItem("5", "проезд", listOf("Первый"))), notes = "примечание", dokDecoding = "док",
            speedRestrictions = listOf(SpeedRestriction("6221", "60")),
            stops = listOf(
                Stop("Чита 1", "", "14:24", note = "2А путь"), Stop("6234", "16:04", "16:46", offRouteArrival = "15:59", offRouteDeparture = "16:50"),
                Stop("вх. Маккавеево", "17:19", "17:26", note = "ДСП Белова"), Stop("Дарасун"), Stop("Карымская", "00:03", "", note = "114 путь")
            ),
            maneuvers = listOf(
                Maneuver("13:00", "13:20", "Чита 1", listOf(ManeuverMove("1 путь", "до", "М2"))),
                Maneuver("00:10", "00:24", "Карымская", listOf(ManeuverMove("114 путь", "за", "М146"), ManeuverMove("М146", "на", "2 путь")))
            )
        )
        assertEquals(
            """
            Дата 1.09.2026  Участок: Чита 1 - Карымская; t=-30°C
            Локомотив: 3ЭС5К №1505;  Депо приписки: ТЧЭ-3
            БИЛ-УТ №123; КР/МП №456; ЭК К:ЕС82
            Приб. безоп.: КЛУБ, САУТ; УСАВП № 789
            Поезд: №9622; вес нт/бр: 4989/7065; осей 324; усл. дл. 77
            Отпр.: 14:24; Приб.: 0:03
            Справку об обеспечении поезда №9622 тормозами с фактическим
            нажатием 2754 передал маш. ТЧЭ-5 Петров
            Расчет ТБ 7065 Х 0,3 ÷ 100 = 22; 7065 Х 0,6 ÷ 100 = 43
            П/торм. 6209 км 8 пк V=60, 6250 км 5 пк V=60;
            ТЧПМ Иванов И. И.  таб. №11
            ТЧМ Машинист; таб. №22; колонна №3; подпись _______
            """.trimIndent(), e.printoutHeader("Машинист", "22", "3")
        )
        assertEquals(
            """
            ман. раб. ст. Чита 1
            1 путь → М2
            ст. Чита 1 2А путь
            14:24
            6234 км 16:04 - 16:46 (0:42)
            вх. Маккавеево
            17:19 - 17:26 (0:07)
            ДСП Белова
            ст. Дарасун
            ст. Карымская 114 путь
            0:03
            ман. раб. ст. Карымская
            114 путь → М146 → 2 путь
            """.trimIndent(), e.stopsLog()
        )
    }

    @Test
    fun printoutSkipsWhatWasNotEntered() {
        val lines = entry().copy(fromStation = "Чита 1", toStation = "Хилок").printoutHeader("М", "1", "2").lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].endsWith("Участок: Чита 1 - Хилок;"))
        assertEquals("", entry().stopsLog())
        val untimed = entry().copy(stops = listOf(Stop("Хилок", "", "01:00"), Stop("Бада")), maneuvers = listOf(Maneuver(station = "Хилок")))
        assertEquals("ст. Хилок\n1:00\nман. раб. ст. Хилок\nст. Бада", untimed.stopsLog())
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
            receiverRole = "ТЧЭ-5", receiverName = "Петров", certificatePassed = true, direction = Direction.ODD,
            tractionMeters = List(4) { EnergyMeter("$it", "1$it") },
            stops = listOf(Stop("Хилок", "01:00", "01:20", "нет", true, "2 путь ЧГ", "00:55", "01:25")),
            tractionMetersOk = false, regenMetersOk = false, metersInHundredths = false, branch = "Юг",
            speedRestrictions = listOf(SpeedRestriction("6221", "60")),
            tractionLegs = listOf(TractionLeg(TractionLeg.KIND_TOLKACH, "А", "Б", listOf(TractionLocomotive("ВЛ85", "9")))),
            orders = listOf(OrderItem("5", "проезд", listOf("Первый", "Второй"))),
            brakeTests = listOf(BrakeTest("6290", "7", "60")), assistantBadge = "123", autopilotTrips = listOf(AutopilotTrip("96", "79"), AutopilotTrip("49", "")), dokDecoding = "д",
            brakeCertificates = listOf(IssuedDocument(1_788_220_800_000, "02:18", "Хилок")), warningForms = listOf(IssuedDocument(1_788_220_800_000, "13:19", "Чита 1")),
            reports = listOf(IssuedDocument(1_788_220_800_000, "14:00", "Чита 1", "текст", "9622", "7065", "324", listOf("a.jpg", "b.pdf"))), otherDocuments = listOf(IssuedDocument(1_788_220_800_000, text = "другое")),
            notes = "без РТ", maneuvers = listOf(Maneuver("01:05", "01:10", "Хилок", listOf(ManeuverMove("114 путь", "за", "М146"), ManeuverMove("М146", "на", "2 путь")))),
            passengerTrips = listOf(PassengerTrip("1", "08:00", "12:30", RouteEntry.VEHICLE_CAR, "70", "09:00", "12:00", "Хилок", "Чита 1"))
        )
        assertEquals(e, RoutesStore.fromJson(RoutesStore.toJson(e)))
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
    fun maneuverMovesMakeOneRoute() {
        fun routes(vararg moves: ManeuverMove) = Maneuver(moves = moves.toList()).routes()
        val first = ManeuverMove("М273", "за", "М275")
        assertEquals(listOf("М273 → М275 → М137 → НМБ"), routes(first, ManeuverMove("М275 ", "за", "М137"), ManeuverMove("М137", "до", "НМБ")))
        assertEquals(listOf("М273 → М275 → М137"), routes(first, ManeuverMove("", "за", "М137")))
        assertEquals(listOf("М273 → М275", "5 путь → М1"), routes(first, ManeuverMove("5 путь", "за", "М1")))
        assertEquals(listOf("М273 → М275 → М273"), routes(first, ManeuverMove("М275", "за", "М273")))
        assertEquals(listOf("114 путь"), routes(ManeuverMove("114 путь")))
        assertEquals(emptyList<String>(), routes(ManeuverMove()))
    }

    @Test
    fun documentsWithPhotosSurviveReplacementFromExcel() {
        val day = 1_788_220_800_000
        val photo = IssuedDocument(day, "02:18", "Хилок", "комментарий", files = listOf("a.jpg"))
        val report = IssuedDocument(day, text = "рапорт", files = listOf("b.jpg"))
        val old = RouteEntry(id = 1, dateMillis = day, brakeCertificates = listOf(photo, IssuedDocument(day, "03:00", "Чита 1")), reports = listOf(report))
        val loaded = RouteEntry(id = 1, dateMillis = day, brakeCertificates = listOf(IssuedDocument(day, "02:18", "Хилок"), IssuedDocument(day, "09:00", "Шилка")))
        val merged = loaded.keepingFilesOf(old)
        assertEquals(listOf(photo, IssuedDocument(day, "09:00", "Шилка")), merged.brakeCertificates)
        assertEquals(listOf(report), merged.reports)
    }

    @Test
    fun actualTimeIsPrintedWhenMarked() {
        val first = Stop("Чита 1", "", "14:24", offRouteDeparture = "14:40")
        val middle = Stop("Дарасун", "16:00", "16:10", offRouteArrival = "16:05")
        val last = Stop("Карымская", "17:30", "", offRouteArrival = "17:50")
        val plain = RouteEntry(id = 1, dateMillis = 0, fromStation = "Чита 1", toStation = "Карымская", stops = listOf(first, middle, last))
        val marked = plain.copy(stops = listOf(first.copy(printOffRoute = true), middle, last.copy(printOffRoute = true)))
        assertTrue("Отпр.: 14:24; Приб.: 17:30" in plain.printoutHeader("", "", ""))
        assertTrue("Отпр.: 14:40; Приб.: 17:50" in marked.printoutHeader("", "", ""))
        assertEquals("ст. Чита 1\n14:40\nст. Дарасун\n16:00 - 16:10 (0:10)\nст. Карымская\n17:50", marked.stopsLog())
        assertEquals("16:05", middle.copy(printOffRoute = true).printed().arrival)
        assertEquals("16:10", middle.copy(printOffRoute = true).printed().departure)
        // Расчёты — по времени маршрута.
        assertEquals("14:24", marked.firstDeparture())
    }

    /** До 1.39 километры хранились отдельно; станция, стёртая переключателем, возвращается. */
    @Test
    fun oldKilometresBecomePlaces() {
        fun read(json: String) = RoutesStore.fromJson(org.json.JSONObject(json)).let { it.fromStation to it.toStation }
        assertEquals("Чита 1" to "6250", read("""{"id":1,"dateMillis":0,"byStations":false,"fromStation":"Чита 1","toStation":"Карымская","fromKm":"","toKm":"6250"}"""))
        assertEquals("6195" to "6250", read("""{"id":1,"dateMillis":0,"byStations":false,"fromStation":"Чита 1","fromKm":"6195","toKm":"6250"}"""))
        assertEquals("Чита 1" to "Карымская", read("""{"id":1,"dateMillis":0,"byStations":true,"fromStation":"Чита 1","toStation":"Карымская","toKm":"6250"}"""))
    }
}
