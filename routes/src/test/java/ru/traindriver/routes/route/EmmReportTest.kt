package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class EmmReportTest {
    private val trip = RouteEntry(
        id = 1, dateMillis = 1_788_220_800_000L, yavka = "12:40", sdachaFinal = "01:20", locoSeries = "3ЭС5К", locoNumber = "1505",
        fromStation = "Чита 1", toStation = "Карымская",
        tractionMeters = listOf(EnergyMeter("100", "200"), EnergyMeter("300", "400")), regenMeters = listOf(EnergyMeter("5", "6"), EnergyMeter(), EnergyMeter()),
        stops = listOf(
            Stop("Чита 1", "", "14:24", note = "2А путь"), Stop("6234", "16:04", "16:46"), Stop("вх. Маккавеево", "17:19", "17:26"),
            Stop("Маккавеево", "17:35", "17:44"), Stop("Карымская", "20:03", "", sideTrack = true, note = "114 путь прот. до М117")
        ),
        speedRestrictions = listOf(SpeedRestriction("Антипиха", "60"), SpeedRestriction("6221", "60"), SpeedRestriction("6229", "50"), SpeedRestriction("Маккавеево", "40"), SpeedRestriction("Туринская", "60")),
        maneuvers = listOf(Maneuver("20:03", "20:24", "Карымская"))
    )

    private fun section(e: RouteEntry, title: String) = EmmReport.sections(e).first { it.title == title }
    private fun print(card: EmmReport.Card) = card.title + ": " + card.lines.joinToString(", ") { "${it.label.trim()} ${it.value}".trim() }

    @Test
    fun stationsInOrderWithWarnings() {
        assertEquals(listOf(
            "Чита 1: Отправление 14:24",
            "Антипиха (без остановки): Предупреждений 1, Антипиха 60 км/ч",
            "Атамановка (без остановки): Предупреждений 2, 6221 км 60 км/ч, 6229 км 50 км/ч",
            "6234 км: Относится к станции Кручина, Прибытие 16:04, Отправление 16:46, Простояли 42 мин / 0:42",
            "вх. Маккавеево: Относится к станции Новая, Прибытие 17:19, Отправление 17:26, Простояли 7 мин / 0:07",
            "Маккавеево: Прибытие 17:35, Отправление 17:44, Простояли 9 мин / 0:09, Предупреждений 1, Маккавеево 40 км/ч",
            "Туринская (без остановки): Предупреждений 1, Туринская 60 км/ч",
            "Карымская: Прибытие 20:03, Боковой путь 114, Маневровая работа 21 мин"
        ), section(trip, "МАРШРУТ СЛЕДОВАНИЯ").cards.map { print(it) })
    }

    @Test
    fun timesAndMetersBySection() {
        assertEquals(listOf("01.09.2026  12:40", "02.09.2026  01:20"), section(trip, "ВРЕМЯ").cards[0].lines.let { listOf(it.first().value, it.last().value) })
        val meters = section(trip, "ЭЛЕКТРОЭНЕРГИЯ").cards
        assertEquals(listOf("Секция 1", "Секция 2"), meters.map { it.title })
        assertEquals(listOf("100", "200", "5", "6"), meters[0].lines.flatMap { listOf(it.value, it.second) })
        assertEquals(listOf("300", "400", "", ""), meters[1].lines.flatMap { listOf(it.value, it.second) })
    }

    @Test
    fun whereFromAndWhereTo() {
        fun route(e: RouteEntry) = EmmReport.sections(e).first().cards.single().lines.map { it.value }
        assertEquals(listOf("Чита 1", "Карымская", "чётное"), route(trip))
        assertEquals(listOf("Шилка", "Чита 1", "нечётное", "восток"), route(trip.copy(fromStation = "Шилка", toStation = "Чита 1")))
        assertEquals(listOf("Карымская", "6250 км", "нечётное"), route(trip.copy(fromStation = "Карымская", toStation = "6250")))
        assertEquals(listOf("", "", ""), route(trip.copy(fromStation = "", toStation = "")))
    }

    @Test
    fun railwayInFull() {
        fun depot(text: String) = section(trip.copy(depotAssignment = text), "ЭЛЕКТРОВОЗ").cards.single().lines
            .filter { it.label == "Депо приписки" || it.label == "Железная дорога" }.map { it.value }
        assertEquals(listOf("ТЧЭ-3 Чита (9403)", "Забайкальская"), depot("ТЧЭ-3 Чита Заб ж.д."))
        assertEquals(listOf("ТЧЭ-7 Абакан (8807)", "Красноярская"), depot("ТЧЭ-7 Абакан Кяр ж. д."))
        assertEquals(listOf("ТЧЭ-1 Тайга З-С ж.д."), depot("ТЧЭ-1 Тайга З-С ж.д."))
        assertEquals(listOf(""), depot(""))
        assertEquals(listOf("ТЧЭ-17 Где-то (8817)", "Красноярская"), depot("ТЧЭ-17 Где-то Кяр ж.д."))
        assertEquals(listOf("Чита", "Забайкальская"), depot("Чита Заб ж.д."))
        ChoiceList.DEPOTS.builtIn.forEach { assertEquals(it, listOf(true, false), depot(it).map { line -> line.endsWith(")") }) }
    }

    @Test
    fun totalsOfRestrictionsAndSideTracks() {
        fun totals(e: RouteEntry) = section(e, "ВСЕГО ЗА ПОЕЗДКУ").cards.single().lines.map { it.value }
        assertEquals(listOf("5", "1"), totals(trip))
        assertEquals(listOf("0", "0"), totals(trip.copy(stops = emptyList(), speedRestrictions = listOf(SpeedRestriction()))))
    }

    @Test
    fun seriesCodes() {
        fun series(name: String) = section(trip.copy(locoSeries = name), "ЭЛЕКТРОВОЗ").cards.single().lines.first().value
        assertEquals("3ЭС5К (253)", series("3ЭС5К"))
        assertEquals("ВЛ80с (1,5) (240)", series("ВЛ80с (1,5)"))
        assertEquals("", series(""))
        assertEquals("2х2ЭС5К (222)", series("2х2ЭС5К"))
        assertEquals(emptyList<String>(), LocomotiveTable.SERIES.filter { LocomotiveTable.emmCode(it) == null })
    }

    @Test
    fun trainToCheck() {
        val e = trip.copy(trainNumber = "9622", nettoT = "4989", bruttoT = "7065", axles = "324", condLength = "77")
        assertEquals(listOf("9622", "4989", "7065", "324", "77"), section(e, "ПОЕЗД (ДЛЯ ПРОВЕРКИ)").cards.single().lines.map { it.value })
    }

    @Test
    fun wayBackEastBranchAndUnknownBranch() {
        val back = trip.copy(fromStation = "Шилка", toStation = "Карымская", maneuvers = emptyList(),
            stops = listOf(Stop("Шилка", "", "10:00"), Stop("Карымская", "14:00")), speedRestrictions = listOf(SpeedRestriction("6353", "60"), SpeedRestriction("Урульга", "50"), SpeedRestriction("6320", "60")))
        assertEquals(listOf("Шилка", "Зубарево (без остановки)", "Урульга (без остановки)", "Карымская"), section(back, "МАРШРУТ СЛЕДОВАНИЯ").cards.map { it.title })
        val byKm = trip.copy(fromStation = "6250", toStation = "6310", stops = emptyList(), maneuvers = emptyList(), speedRestrictions = listOf(SpeedRestriction("6302", "60")))
        assertEquals("К какой станции — непонятно: выберите восток или юг в разделе 1", section(byKm, "МАРШРУТ СЛЕДОВАНИЯ").cards.single().title)
    }

    @Test
    fun onlyPassenger() {
        val e = RouteEntry(id = 1, dateMillis = trip.dateMillis, passengerTrips = listOf(PassengerTrip(vehicle = RouteEntry.VEHICLE_CAR, from = "Шилка", to = "Чита 1", departure = "10:00", arrival = "15:00")))
        val only = EmmReport.sections(e).single()
        assertEquals(listOf("УАЗ", "Шилка", "10:00", "Чита 1", "15:00"), only.cards.single().lines.map { it.value })
    }

    @Test
    fun passedByAndStoppedBetweenStations() {
        val e = trip.copy(maneuvers = emptyList(), stops = listOf(
            Stop("Чита 1", "", "08:15"), Stop("вх Новая", "09:39", "09:51"), Stop("Новая-Маккавеево", sideTrack = true, note = "непр. путь"),
            Stop("Маккавеево", sideTrack = true, note = "1 путь"), Stop("Карымская", "11:00")
        ), speedRestrictions = listOf(SpeedRestriction("6229", "50")))
        assertEquals(listOf(
            "Чита 1: Отправление 08:15", "Атамановка (без остановки): Предупреждений 1, 6229 км 50 км/ч",
            "вх Новая: Относится к станции Кручина, Прибытие 09:39, Отправление 09:51, Простояли 12 мин / 0:12",
            "Новая-Маккавеево (без остановки): Относится к станции Новая, Боковой путь непр. путь",
            "Маккавеево (без остановки): Боковой путь 1", "Карымская: Прибытие 11:00"
        ), section(e, "МАРШРУТ СЛЕДОВАНИЯ").cards.map { print(it) })
        assertEquals("Маккавеево", LineStations.previousStation("Новая-Маккавеево", false, null))
        assertEquals(null, LineStations.section("П-Завод"))
    }

    @Test
    fun stopBetweenStationsAlwaysTellsItsStation() {
        fun owner(place: String, e: RouteEntry = trip) = section(e.copy(maneuvers = emptyList(), speedRestrictions = emptyList(), stops = listOf(Stop(place, "23:30", "01:05"))), "МАРШРУТ СЛЕДОВАНИЯ").cards.single().lines
            .also { assertEquals("95 мин / 1:35", it.first { line -> line.label == "Простояли" }.value) }.find { it.label == "Относится к станции" }?.value
        for (place in listOf("6234", "6234 км", "6234км 5 пк")) assertEquals(place, "Кручина", owner(place))
        for (place in listOf("Новая-Маккавеево", "Новая – Маккавеево", "перегон Новая-Маккавеево", "пер. Новая — Маккавеево")) assertEquals(place, "Новая", owner(place))
        assertEquals("укажите откуда и куда в разделе 1", owner("6234", trip.copy(toStation = "")))
        assertEquals("укажите откуда и куда в разделе 1", owner("Новая-Маккавеево", trip.copy(toStation = "")))
        assertEquals("выберите восток или юг в разделе 1", owner("6380", trip.copy(toStation = "6400")))
        assertEquals("Зубарево", owner("6380", trip.copy(toStation = "Шилка")))
        assertEquals(null, owner("Маккавеево"))
    }
}
