package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OldWorkbookTest {

    private val day = MoscowTime.withDate(1_767_258_000_000, 2016, 0, 18)

    /** Лист прежнего образца; [down] и [right] сдвигают всё содержимое. */
    private fun sheet(down: Int = 0, right: Int = 0, without: String = "", vararg data: Pair<String, Any>): OldWorkbook {
        val labels = mapOf(
            "A1" to "№ маршрута", "A2" to "Дата", "A3" to "Явка", "A4" to "Начало приемки", "A5" to "Сд. пред. бриг.", "A6" to "Выход КП", "A7" to "Заход КП",
            "A8" to "Сдача лок-ва", "A9" to "Сдача", "A10" to "Направление", "A11" to "Приб. безоп.", "A12" to "№ кассеты", "A13" to "№ карты", "B13" to "К:", "A14" to "п/м",
            "A16" to "\"тяга\" 1 сек", "A17" to "\"тяга\" 2 сек", "A18" to "\"тяга\" 3 сек", "A19" to "\"тяга\" 4 сек",
            "A21" to "\"рекуп\" 1 сек", "A22" to "\"рекуп\" 2 сек", "A23" to "\"рекуп\" 3 сек", "A24" to "\"рекуп\" 4 сек",
            "D1" to "серия эл-за", "D2" to "№ эл-за", "D3" to "Приписка", "D4" to "№ поезда", "D5" to "Вес поезда", "D6" to "Кол-во осей", "D7" to "Усл. Длина",
            "D12" to "Сдал", "D13" to "Принял", "D14" to "t⁰=", "E15" to "Замечания",
            "F1" to "следование пассажиром", "F2" to "Явка", "F3" to "Сдача", "F4" to "№ поезда", "F5" to "Отпр.", "F6" to "Приб.", "F7" to "направл.",
            "F10" to "От", "G10" to "До", "H10" to "Вид", "I10" to "Серия", "J10" to "№", "K10" to "Серия", "L10" to "№", "M10" to "Серия", "N10" to "№", "O10" to "Серия", "P10" to "№",
            "E27" to "примечания", "A28" to "станция или км", "B28" to "приб", "C28" to "отпр", "H28" to "№ поезда", "I28" to "нетто", "J28" to "брутто", "K28" to "осей", "L28" to "усл. дл.",
            "A67" to "общее время простоя", "O15" to "нажатие на ось", "P15" to "кол-во осей", "O26" to "всего", "P31" to "во II факт."
        )
        val cells = (labels.filterValues { it != without } + data).entries.associate { (cell, value) ->
            val letters = cell.takeWhile { it.isLetter() }
            "${letters.last() + right}${cell.drop(letters.length).toInt() + down}" to if (value is Number) CellValue.Number(value.toDouble()) else CellValue.Text("$value")
        }
        return OldWorkbook(cells)
    }

    private val trip = arrayOf<Pair<String, Any>>(
        "B1" to 1814, "B2" to 42387, "B3" to 0.5, "B4" to "12:39", "B8" to 0.75, "B9" to 0.8125, "B10" to "Чита 1", "C10" to "6386 км", "B11" to "БИЛ-УТ", "C11" to 5, "C13" to "ВВ12", "B14" to "Иванов",
        "B16" to 100, "C16" to 350, "B22" to 7, "C22" to 9, "E1" to "3ЭС5К", "E2" to "005/014", "E3" to "Чита Заб ж.д.", "E4" to 2858, "E5" to 6324, "E6" to 288, "E7" to 69,
        "E12" to "Сидоров", "E13" to "Петров", "E16" to "t=-19°C", "E17" to "пр. #6 на след. пассажиром",
        "G4" to "УАЗ", "G5" to 0.25, "G7" to "Хилок", "H7" to "Чита 1", "I2" to 0.5, "I4" to 2681, "I7" to "Карымская", "J7" to "Чита 1",
        "F11" to "Чита 1", "G11" to "Карымская", "H11" to "2-я тяга", "I11" to "ВЛ85", "J11" to 209, "K11" to "ЭП1", "L11" to 7,
        "O17" to 3.5, "P17" to 12, "O21" to 8.5, "P21" to 260, "O24" to 9.25, "P24" to 4, "Q31" to 120,
        "A29" to "Чита 1", "E29" to "ман. раб. М114->32 путь->М14", "A30" to "Чита 1", "C30" to "8:41(7:10)", "E30" to "55 путь",
        "A31" to "6112 км", "B31" to 0.375, "C31" to 0.5, "A32" to "Карымская", "B32" to "13:00", "K32" to 8, "A33" to "Карымская", "E33" to "35 путь->М73"
    )

    @Test
    fun everythingGoesToItsField() {
        val old = sheet(data = trip)
        assertEquals(emptyList<String>(), old.missing)
        val e = old.entry(7, day)
        assertEquals(
            RouteEntry(
                id = 7, dateMillis = day, routeNumber = "1814", yavka = "12:00", priemkaStart = "12:39", sdachaStart = "18:00", sdachaFinal = "19:30",
                fromStation = "Чита 1", toStation = "6386", safetyDeviceType = "БИЛ-УТ", safetyDeviceNumber = "5", cardNumber = "ВВ12", assistantDriver = "Иванов",
                locoSeries = "3ЭС5К", locoNumber = "005/014", depotAssignment = "Чита Заб ж.д.", trainNumber = "2858", bruttoT = "6324", axles = "288", condLength = "69", temperatureC = "-19",
                handoverName = "Сидоров", receiverName = "Петров", metersInHundredths = false,
                tractionMeters = listOf(EnergyMeter("100", "350"), EnergyMeter(), EnergyMeter()), regenMeters = listOf(EnergyMeter(), EnergyMeter("7", "9"), EnergyMeter()),
                passengerTrips = listOf(
                    PassengerTrip("", "", "", RouteEntry.VEHICLE_CAR, "", "06:00", "", "Хилок", "Чита 1"),
                    PassengerTrip("", "12:00", "", RouteEntry.VEHICLE_TRAIN, "2681", "", "", "Карымская", "Чита 1")
                ),
                tractionLegs = listOf(TractionLeg(TractionLeg.KIND_DOUBLE, "Чита 1", "Карымская", listOf(TractionLocomotive("ВЛ85", "209"), TractionLocomotive("ЭП1", "7")))),
                trainChanges = listOf(TrainChange("Карымская", axles = "8")), notes = "пр. #6 на след. пассажиром", densityFact2 = "120",
                brakeShoeRows = BrakeShoeCategories.DEFAULT.mapIndexed { i, r -> r.copy(axles = mapOf(0 to "12", 4 to "260")[i] ?: "") } + BrakeShoeRow("", "9.25", "4"),
                stops = listOf(Stop("Чита 1", "", "08:41", note = "55 путь, отпр. (7:10)"), Stop("6112", "09:00", "12:00"), Stop("Карымская", "13:00", "")),
                maneuvers = listOf(
                    Maneuver("", "", "Чита 1", listOf(ManeuverMove("М114", "на", "32 путь"), ManeuverMove("32 путь", "за", "М14"))),
                    Maneuver("", "", "Карымская", listOf(ManeuverMove("35 путь", "за", "М73")))
                )
            ), e
        )
    }

    @Test
    fun movedRowsAndColumnsChangeNothing() {
        assertEquals(sheet(data = trip).entry(7, day), sheet(3, 2, data = trip).entry(7, day))
    }

    @Test
    fun missingLabelIsNamed() {
        assertEquals(listOf("Вес поезда"), sheet(without = "Вес поезда", data = trip).missing)
        assertTrue(OldWorkbook(mapOf("A1" to CellValue.Text("Явка"))).isOther)
        assertTrue(sheet().isEmpty)
    }
}
