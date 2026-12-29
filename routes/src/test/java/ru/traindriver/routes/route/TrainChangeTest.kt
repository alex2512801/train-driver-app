package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TrainChangeTest {

    private val table = EnergyNormTable.parse(File("src/main/assets/energy_norms.csv").readText())

    /** Карымская — Чита 1, в Дарасуне отцепили 12 вагонов. */
    private val whole = RouteEntry(
        id = 1, dateMillis = 1_788_220_800_000, fromStation = "Карымская", toStation = "Чита 1", locoSeries = "3ЭС5К",
        trainNumber = "3501", nettoT = "4000", bruttoT = "6000", axles = "240", condLength = "60",
        brakeShoeRows = BrakeShoeCategories.DEFAULT.map { if (it.coefficient == "7") it.copy(axles = "240") else it }, densityFact2 = "70",
        stops = listOf(Stop("Карымская", "", "10:00"), Stop("Дарасун", "11:00", "12:00"), Stop("Чита 1", "14:00"))
    )
    private val change = TrainChange("Дарасун", nettoT = "3200", bruttoT = "4800", axles = "192", condLength = "48")
    private val trip = whole.copy(trainChanges = listOf(change))

    @Test
    fun laterTrainKeepsWhatDidNotChange() {
        val (first, second) = trip.compositions()
        assertEquals("6000", first.bruttoT)
        assertEquals(listOf("3501", "4800", "192", "48", ""), listOf(second.trainNumber, second.bruttoT, second.axles, second.condLength, second.densityFact2))
        assertEquals("нетто −800 т, брутто −1200 т, осей −48, усл. длина −12", second.differenceFrom(first))
        assertEquals("Лишние 48", -48.0, second.brakeShoeTotals().axlesMismatch!!, 0.0)
    }

    @Test
    fun normIsCountedByStretches() {
        val norm = EnergyNorm.calculate(trip, table)
        val k = table.coefficient("3ЭС5К", 25, 30, false)!!
        assertNull(norm.problem)
        assertEquals(k * 31 * 6000 / 1e6, norm.parts[0].second, 1e-9)
        assertEquals(k * 69 * 4800 / 1e6, norm.parts[1].second, 1e-9)
        assertTrue(norm.parts[1].first, norm.parts[1].first.startsWith("Дарасун - Чита 1"))
        val plain = EnergyNorm.calculate(whole, table)
        assertEquals(plain.parts.drop(1), norm.parts.drop(2))
        // Состав "изменился" на такой же — норма прежняя.
        assertEquals(plain.norm!!, EnergyNorm.calculate(whole.copy(trainChanges = listOf(TrainChange("Дарасун"))), table).norm!!, 1e-9)
        for (place in listOf("", "Могзон", "Шилка")) assertNotNull(place, EnergyNorm.calculate(whole.copy(trainChanges = listOf(change.copy(place = place))), table).problem)
        assertNotNull(EnergyNorm.calculate(whole.copy(trainChanges = listOf(change, change.copy(place = "Туринская"))), table).problem)
    }

    @Test
    fun severalChangesAndReserve() {
        val e = whole.copy(trainChanges = listOf(change, TrainChange("Чита 2", trainNumber = "4100")))
        val parts = EnergyNorm.calculate(e, table).parts
        assertEquals(3 * 0.075, parts[2].second, 1e-9)
        assertEquals(66, e.trainStretches()!![1].km)
    }

    @Test
    fun workbookGetsTrainsAndForces() {
        val done = trip.copy(trainChanges = listOf(change.copy(brakeShoeRows = BrakeShoeCategories.DEFAULT.map { if (it.coefficient == "7") it.copy(axles = "192") else it })))
        val cells = RouteWorkbook.cells(done)
        fun number(cell: String) = ((cells[cell] as? CellValue.Styled)?.value ?: cells[cell] as? CellValue).let { (it as? CellValue.Number)?.value }
        assertEquals(listOf(3501.0, 4000.0, 6000.0, 240.0, 60.0), listOf("N", "O", "P", "Q", "R").map { number(it + 30) })
        assertEquals(listOf(3501.0, 3200.0, 4800.0, 192.0, 48.0), listOf("N", "O", "P", "Q", "R").map { number(it + 31) })
        assertNull(number("N32"))
        // 192 × 7 = 1344 — ровно 0,28 веса, а ступень считается, только если нажатия больше: остаётся 0,33.
        assertEquals(1584.0, number("X26")!!, 0.0)
        assertEquals(1344.0, number("Y26")!!, 0.0)
        // Справку на новый состав не заполняли — нажатия нет, а место подписано.
        assertEquals(CellValue.Styled(CellValue.Empty, "U24"), RouteWorkbook.cells(trip)["Y26"])
        assertEquals(CellValue.Empty, RouteWorkbook.cells(whole)["N30"])

        val plain = cells.mapValues { (_, v) -> if (v is CellValue.Styled) v.value else v }.filterValues { it !is CellValue.Formula && it != CellValue.Empty }
        val read = RouteWorkbookReader.entry(plain, 1, whole.dateMillis)
        assertEquals(listOf(change.copy(trainNumber = "3501")), read.trainChanges)
        assertEquals("", read.notes)
        assertEquals(done.trainChanges[0].brakeShoeRows, read.keepingFilesOf(done).trainChanges[0].brakeShoeRows)
    }

    @Test
    fun missingStationsAreAddedToTheJourney() {
        val rows = trip.copy(stops = listOf(Stop("Туринская", "10:30", "10:40"), Stop("вх Новая", "12:30", "12:40"), Stop("Чита 2", "13:00", "13:10"))).journeyWithChanges()
        assertEquals(listOf("Карымская", "Туринская", "Дарасун", "вх Новая", "Чита 2", "Чита 1"), rows.map { it.stop.place })
        assertEquals(listOf("6000", null, "4800", null, null, null), rows.map { it.train?.bruttoT })
        assertEquals(whole.journeyRows(), whole.journeyWithChanges().map { it.stop })
        assertEquals(listOf("Карымская", "Дарасун", "Чита 1"), trip.copy(stops = emptyList()).journeyWithChanges().map { it.stop.place })
    }

    @Test
    fun printoutAndEmmShowBothTrains() {
        val text = trip.printoutHeader("", "", "")
        assertTrue(text, "Поезд: №3501; вес нт/бр: 4000/6000; осей 240; усл. дл. 60\nИзменение состава, ст. Дарасун: №3501; вес нт/бр: 3200/4800; осей 192; усл. дл. 48" in text)
        assertTrue(text, "Расчет ТБ 4800 Х 0,3 ÷ 100 = 15" in text)
        val cards = EmmReport.sections(trip).first { it.title.startsWith("ПОЕЗД") }.cards
        assertEquals(listOf("Отправились", "После изменения: Дарасун"), cards.map { it.title })
        assertEquals("4800", cards[1].lines.first { it.label == "Вес брутто" }.value)
        assertEquals(listOf(""), EmmReport.sections(whole).first { it.title.startsWith("ПОЕЗД") }.cards.map { it.title })
    }

    @Test
    fun onlyOneCertificateIsPassed() {
        fun rows(axles: String) = listOf(BrakeShoeRow("", "10", axles))
        val two = whole.copy(
            trainNumber = "3501", brakeShoeRows = rows("20"), receiverRole = "ТЧЭ-5", receiverName = "Петров", certificatePassed = false,
            extraCertificates = listOf(ExtraCertificate(trainNumber = "3777", bruttoT = "4000", axles = "30", brakeShoeRows = rows("30")))
        )
        fun marks(e: RouteEntry) = listOf(e.isPassed(0), e.isPassed(1))
        fun stamp(e: RouteEntry) = e.printoutHeader("", "", "").replace("\n", " ")
        assertEquals(listOf(false, false), marks(two))
        val second = two.withPassed(1, true)
        assertEquals(listOf(false, true), marks(second))
        assertTrue(stamp(second), "поезда №3777 тормозами" in stamp(second) && "нажатием 300 передал" in stamp(second) && "№3501 тормозами" !in stamp(second))
        assertEquals(CellValue.Number(3777.0), RouteWorkbook.cells(second)["CT1"])
        assertEquals(CellValue.Number(300.0), RouteWorkbook.cells(second)["CU1"])
        val first = second.withPassed(0, true)
        assertEquals(listOf(true, false), marks(first))
        assertTrue(stamp(first), "поезда №3501 тормозами" in stamp(first) && "нажатием 200 передал" in stamp(first))
        assertEquals(CellValue.Empty, RouteWorkbook.cells(first)["CT1"])
        assertEquals(listOf(false, false), marks(first.withPassed(0, false)))
        // Составов два, справку передали на первый.
        val change = trip.withPassed(0, true)
        assertEquals(listOf(true, false), marks(change))
        assertEquals(listOf(false, true), marks(change.withPassed(1, true)))
    }

    @Test
    fun stampTakesPassedCertificate() {
        val sheet = "<row r=\"1\"><c r=\"AG1\"><f>\"поезда №\"&amp;\$E\$4&amp;\" тормозами \"&amp;\$U\$31&amp;\" передал \"</f></c></row>"
        val fixed = StampRepair.repair(sheet)
        assertTrue(fixed, "IF(\$CT\$1=\"\",\$E\$4,\$CT\$1)&amp;\" тормозами \"&amp;IF(\$CU\$1=\"\",\$U\$31,\$CU\$1)&amp;\" передал" in fixed)
        assertEquals(fixed, StampRepair.repair(fixed))
    }

    @Test
    fun mountainCalcByTick() {
        fun cells(e: RouteEntry) = RouteWorkbook.cells(e).mapValues { (_, v) -> if (v is CellValue.Styled) v.value else v }
        assertEquals(listOf(CellValue.Text("нет"), CellValue.Text("да")), listOf(whole, whole.copy(mountainBrakeCalc = true)).map { cells(it)["CW2"] })
        for (tick in listOf(false, true)) assertEquals(tick, RouteWorkbookReader.entry(cells(whole.copy(mountainBrakeCalc = tick)), 1, whole.dateMillis).mountainBrakeCalc)
        assertTrue(RouteWorkbook.mark(whole, true) != RouteWorkbook.mark(whole.copy(mountainBrakeCalc = true), true))
        for (quote in listOf("\"", "&quot;")) {
            val fixed = StampRepair.repair("<row r=\"1\"><c r=\"AG1\"><f>\$U\$11&amp;$quote; $quote&amp;\$U\$12&amp;$quote$quote&amp;CHAR(13)&amp;CHAR(10)&amp;${quote}П/торм.$quote</f></c></row>")
            assertTrue(fixed, "\$U\$11&amp;IF(\$CW\$2=\"нет\",\"\",$quote; $quote&amp;\$U\$12)&amp;IF(\$CV\$1=" in fixed)
            assertEquals(fixed, StampRepair.repair(fixed))
        }
    }

    @Test
    fun everyTrainHasItsBrakeCalc() {
        val calc = "Расчет ТБ 4800 Х 0,3 ÷ 100 = 15"
        assertEquals(listOf(calc), trip.brakeCalcAfterChanges())
        assertEquals(CellValue.Text(calc), RouteWorkbook.cells(trip)["CV1"])
        val mountain = trip.copy(mountainBrakeCalc = true)
        assertEquals(CellValue.Text("$calc; 4800 Х 0,6 ÷ 100 = 29"), RouteWorkbook.cells(mountain)["CV1"])
        assertTrue("Расчет ТБ 6000 Х 0,3 ÷ 100 = 18; 6000 Х 0,6 ÷ 100 = 36\n" in mountain.printoutHeader("", "", ""))
        assertEquals(CellValue.Empty, RouteWorkbook.cells(whole)["CV1"])
        assertEquals(emptyList<String>(), whole.copy(trainChanges = listOf(TrainChange("Дарасун", trainNumber = "4100"))).brakeCalcAfterChanges())
        val sheet = "<row r=\"1\" ht=\"15.75\"><c r=\"AG1\"><f>\$U\$12&amp;\"\"&amp;CHAR(13)&amp;CHAR(10)&amp;\"П/торм.\"</f></c></row>"
        val fixed = StampRepair.repair(sheet)
        assertTrue(fixed, "\$U\$12&amp;IF(\$CV\$1=\"\",\"\",CHAR(13)&amp;CHAR(10)&amp;\$CV\$1)&amp;\"\"&amp;CHAR(13)" in fixed)
        assertEquals(fixed, StampRepair.repair(fixed))
        val high = StampRepair.fit(fixed, CellValue.Text(calc))
        assertTrue(high, "ht=\"17.0\"" in high && "customHeight=\"1\"" in high)
        assertEquals(high, StampRepair.fit(high, CellValue.Text(calc)))
        assertEquals(fixed, StampRepair.fit(fixed, CellValue.Empty))
    }
}
