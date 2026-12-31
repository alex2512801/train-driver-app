package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTripTest {
    private val series = LocomotiveTable.SERIES
    private val depots = listOf("ТЧЭ-3 Чита Заб ж.д.", "ТЧЭ-1 Хилок Заб ж.д.", "ТЧЭ-7 Белогорск ДВост ж.д.", "ТЧЭ-5 Иркутск ВСиб ж.д.", "ТЧЭ-2 Боготол Красн ж.д.")

    private fun trip(stops: List<Stop> = emptyList(), speedRestrictions: List<SpeedRestriction> = emptyList(), fromStation: String = "") =
        RouteEntry(id = 1, dateMillis = 0, stops = stops, speedRestrictions = speedRestrictions, fromStation = fromStation)

    private fun parse(said: String, trip: RouteEntry = trip()) = VoiceTrip.parse(said, trip, depots, series)
    private fun fill(said: String, trip: RouteEntry = trip()): RouteEntry {
        val result = parse(said, trip)
        assertEquals(said, emptyList<String>(), result.unknown)
        return result.applyTo(trip)
    }

    @Test fun times() {
        val trip = fill("явка восемь двадцать начало приемки восемь сорок окончание приемки девять двадцать пять выход ка пэ девять сорок заход контрольный пост двадцать один ноль пять")
        assertEquals(listOf("08:20", "08:40", "09:25", "09:40", "21:05"), listOf(trip.yavka, trip.priemkaStart, trip.priemkaEnd, trip.kpVyhod, trip.kpZahod))
    }

    @Test fun timesOfTheEnd() {
        val trip = fill("сдача предыдущей бригады семь десять начало сдачи локомотива двадцать часов пять минут конец сдачи двадцать тридцать сдача двадцать один час")
        assertEquals(listOf("07:10", "20:05", "20:30", "21:00"), listOf(trip.sdachaPrevCrew, trip.sdachaStart, trip.sdachaEnd, trip.sdachaFinal))
        assertEquals("07:10", fill("предыдущая бригада сдала семь десять").sdachaPrevCrew)
    }

    @Test fun trainInOnePhrase() {
        val trip = fill(
            "поезд номер две тысячи сто сорок один электровоз три эс пять ка номер тысяча семьсот сорок три приписка чита вес шесть тысяч триста двадцать нетто четыре тысячи пятьсот " +
                "осей двести восемьдесят условная длина семьдесят один температура минус двадцать пять"
        )
        assertEquals(listOf("2141", "3ЭС5К", "1743", "ТЧЭ-3 Чита Заб ж.д."), listOf(trip.trainNumber, trip.locoSeries, trip.locoNumber, trip.depotAssignment))
        assertEquals(listOf("6320", "4500", "280", "71", "-25"), listOf(trip.bruttoT, trip.nettoT, trip.axles, trip.condLength, trip.temperatureC))
    }

    @Test fun numberBeforeAxles() {
        val trip = fill("вес шесть тысяч триста двести восемьдесят осей условная семьдесят один")
        assertEquals(listOf("6300", "280", "71"), listOf(trip.bruttoT, trip.axles, trip.condLength))
    }

    @Test fun locomotive() {
        fun loco(said: String) = fill(said).let { it.locoSeries to it.locoNumber }
        assertEquals("ВЛ80р (1,5)" to "1676/1592", loco("электровоз вэ эл восемьдесят эр полтора тысяча шестьсот семьдесят шесть дробь тысяча пятьсот девяносто два"))
        assertEquals("" to "1743", loco("электровоз тысяча семьсот сорок три"))
        assertEquals("ЭП1М" to "512", loco("серия э пэ один эм номер пятьсот двенадцать"))
        assertEquals("ВЛ85" to "032", loco("электровоз вэ эл восемьдесят пять ноль тридцать два"))
        // Сколько секций, не сказано — на выбор.
        val asked = parse("электровоз вэ эл восемьдесят эр тысяча шестьсот").lines
        assertEquals(listOf("ВЛ80р (1)", "ВЛ80р (1,5)"), asked[0].options)
        assertEquals("1600", asked[1].value)
    }

    @Test fun depotIsOfferedWhenNotUnderstood() {
        assertEquals(depots, parse("приписка магазин").lines.single().options)
        assertEquals("ТЧЭ-7 Белогорск ДВост ж.д.", fill("приписка белогорск").depotAssignment)
        assertEquals("ТЧЭ-5 Иркутск ВСиб ж.д.", fill("депо номер пять").depotAssignment)
    }

    @Test fun stops() {
        val trip = fill("стоянка шесть тысяч пятисотый километр прибытие десять двадцать отправление десять сорок стоянка шилка прибытие одиннадцать пятнадцать боковой путь отправление одиннадцать тридцать")
        assertEquals(listOf(Stop("6500", "10:20", "10:40"), Stop("Шилка", "11:15", "11:30", sideTrack = true)), trip.stops)
    }

    @Test fun departureGoesToTheLastStop() {
        val trip = trip(stops = listOf(Stop("Хилок", "10:20")))
        assertEquals(listOf(Stop("Хилок", "10:20", "10:40")), fill("отправление десять сорок", trip).stops)
        assertEquals(listOf(Stop("Хилок", "10:20", "10:40")), fill("отправление хилок десять сорок", trip).stops)
        // Уже записанное отправление не затирается молча: старое видно.
        val again = parse("отправление хилок десять пятьдесят", trip(stops = listOf(Stop("Хилок", "10:20", "10:40"))))
        assertEquals(listOf(Stop("Хилок", "10:20", "10:40"), Stop("Хилок", "", "10:50")), again.applyTo(trip(stops = listOf(Stop("Хилок", "10:20", "10:40")))).stops)
    }

    @Test fun firstDepartureIsFromTheStart() =
        assertEquals(listOf(Stop("Чита 1", "", "10:05")), fill("отправление десять ноль пять", trip(fromStation = "Чита 1")).stops)

    @Test fun placeAndTimesWithoutWords() =
        assertEquals(listOf(Stop("Шилка", "10:15", "10:40")), fill("станция шилка десять пятнадцать десять сорок").stops)

    @Test fun trackOfTheStop() {
        val stop = fill("стоянка шилка третий путь прибытие десять двадцать").stops.single()
        assertEquals(Stop("Шилка", "10:20", note = "3 путь"), stop)
    }

    @Test fun severalWarnings() {
        val trip = fill("предупреждения шесть тысяч двести двадцать первый километр шестьдесят шесть тысяч двести тридцать пять скорость сорок шестьдесят два сорок пятьдесят станция шилка двадцать пять")
        assertEquals(listOf(SpeedRestriction("6221", "60"), SpeedRestriction("6235", "40"), SpeedRestriction("6240", "50"), SpeedRestriction("Шилка", "25")), trip.speedRestrictions)
    }

    @Test fun knownWarningIsChanged() {
        val trip = trip(speedRestrictions = listOf(SpeedRestriction("6221", "60")))
        val result = parse("предупреждение шесть тысяч двести двадцать один сорок", trip)
        assertEquals("60", result.lines.single().old)
        assertEquals(listOf(SpeedRestriction("6221", "40")), result.applyTo(trip).speedRestrictions)
    }

    @Test fun stationAfterWarningsStartsAStop() {
        val trip = fill("предупреждение шесть тысяч двести двадцать один шестьдесят станция шилка прибытие десять двадцать")
        assertEquals(listOf(SpeedRestriction("6221", "60")), trip.speedRestrictions)
        assertEquals(listOf(Stop("Шилка", "10:20")), trip.stops)
    }

    @Test fun direction() {
        val trip = fill("откуда чита один куда шилка")
        assertEquals("Чита 1" to "Шилка", trip.fromStation to trip.toStation)
    }

    @Test fun brakeTest() =
        assertEquals(listOf(BrakeTest("6221", "5", "55/60")), fill("проба тормозов шесть тысяч двести двадцать первый километр пикет пять скорость пятьдесят пять шестьдесят").brakeTests)

    @Test fun nothingIsLostSilently() {
        assertEquals(listOf("дорога"), parse("дорога явка восемь двадцать").unknown)
        assertEquals(1, parse("явка дорога").unknown.size)
        assertTrue(parse("вес сто двадцать три четыреста пятьдесят шесть").lines.isEmpty())
    }

    @Test fun lastSaidWins() {
        val lines = parse("явка восемь двадцать явка восемь тридцать").lines
        assertEquals("08:30", lines.single().value)
    }

    @Test fun removedAndCorrected() {
        val result = parse("стоянка шесть тысяч пятисотый километр прибытие десять двадцать явка восемь")
        val left = result.lines.filterNot { it.title.contains("прибытие") }.map { if (it.title == "Явка") it.with("08:15") else it }
        val trip = result.applyTo(trip(), left)
        assertEquals(listOf(Stop("6500")), trip.stops)
        assertEquals("08:15", trip.yavka)
    }

    /** Так распознаватель слышит то, чего нет в его словаре. */
    @Test fun misheard() {
        val trip = fill("выход как девять сорок электровоз три вес пять ко номер двенадцать ноль семь до путь белогорск без шесть тысяч сто осеть двести восемьдесят япка на восемь двадцать")
        assertEquals("280" to "08:20", trip.axles to trip.yavka)
        assertEquals(listOf("09:40", "3ЭС5К", "1207", "ТЧЭ-7 Белогорск ДВост ж.д.", "6100"), listOf(trip.kpVyhod, trip.locoSeries, trip.locoNumber, trip.depotAssignment, trip.bruttoT))
        assertEquals(listOf(Stop("Куэнга", "10:20"), Stop("6500", "11:00")), fill("стоянка куэнка прибытие десять двадцать стоянка шесть тысяч пяти сотый километр прибытие одиннадцать").stops)
    }

    @Test fun rowsOfOneStopStayTogether() {
        val lines = parse("стоянка шилка прибытие десять двадцать явка восемь отправление шилка десять сорок").lines
        assertEquals(listOf("Остановка", "    прибытие", "    отправление", "Явка"), lines.map { it.title })
        assertEquals(listOf(true, false, false, false), lines.map { it.opens })
    }

    /** "Вес" и "осей" не расслышаны. */
    @Test fun lostShortWords() {
        for (said in listOf("поезд пять тысяч триста восемьдесят восемь вес семь тысяч десять семь триста двадцать девять условная восемьдесят", "поезд пять тысяч триста восемьдесят восемь семь тысяч десять оси триста двадцать девять", "поезд пять тысяч триста восемьдесят восемь семь тысяч десять триста двадцать девять")) {
            val trip = fill(said)
            assertEquals(said, listOf("5388", "7010", "329"), listOf(trip.trainNumber, trip.bruttoT, trip.axles))
        }
        assertEquals("5300" to "", fill("вес пять тысяч триста").let { it.bruttoT to it.axles })
    }
}
