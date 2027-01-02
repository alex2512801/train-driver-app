package ru.traindriver.routes.route

/** Чего в поездке не хватает и что не сходится. Сохранить её можно и так: поездка бывает ещё не закончена. */
object TripCheck {
    enum class Section { TIME, TRAIN, ENERGY, JOURNEY, PASSENGER, ORDERS, TRACTION, MANEUVERS, BRAKES, DOCUMENTS, BRAKE_TESTS, RESTRICTIONS, PRINT }

    data class Problem(val section: Section, val text: String)

    /** Столько от явки до сдачи и на одной остановке не бывает: скорее всего, перепутано время. */
    private const val TOO_LONG_WORK = 18 * 60
    private const val TOO_LONG_STOP = 12 * 60

    private fun isRideOnly(e: RouteEntry) = e.passengerTrips.isNotEmpty() &&
        listOf(e.fromStation, e.toStation, e.yavka, e.sdachaFinal, e.trainNumber, e.locoNumber).all { it.isBlank() }

    fun problems(e: RouteEntry): List<Problem> {
        val result = mutableListOf<Problem>()
        fun add(section: Section, text: String) { result.add(Problem(section, text)) }
        fun missing(section: Section, prefix: String, vararg fields: Pair<String, String>) {
            val empty = fields.filter { it.second.isBlank() }.map { it.first }
            if (empty.isNotEmpty()) add(section, prefix + empty.joinToString(", "))
        }
        if (!isRideOnly(e)) {
            missing(Section.TIME, "Не вписано: ", "явка" to e.yavka, "сдача" to e.sdachaFinal, "откуда" to e.fromStation, "куда" to e.toStation)
            if (e.needsBranchChoice() && e.branch.isBlank()) add(Section.TIME, "Не выбрано: восток или юг")
            e.workMinutes()?.takeIf { it > TOO_LONG_WORK }?.let { add(Section.TIME, "От явки ${e.yavka} до сдачи ${e.sdachaFinal} выходит ${WorkTime.format(it)}") }
            val train = arrayOf("вес брутто" to e.bruttoT, "оси" to e.axles, "условная длина" to e.condLength)
            // Электровоз резервом идёт без состава.
            missing(Section.TRAIN, "Не вписано: ", "серия электровоза" to e.locoSeries, "номер электровоза" to e.locoNumber, "номер поезда" to e.trainNumber, *(if (e.isReserveForNorm()) emptyArray() else train))
            energy(e) { add(Section.ENERGY, it) }
            journey(e) { add(Section.JOURNEY, it) }
            missing(Section.PRINT, "Не вписан ", "помощник" to e.assistantDriver)
        }
        e.passengerTrips.forEachIndexed { i, t ->
            missing(Section.PASSENGER, if (e.passengerTrips.size > 1) "Пассажиром ${i + 1}, не вписано: " else "Пассажиром, не вписано: ", "явка" to t.yavka, "сдача" to t.sdacha, "откуда" to t.from, "куда" to t.to)
        }
        val shoes = e.brakeShoeTotals()
        if (shoes.totalAxles > 0 && (shoes.axlesMismatch ?: 0.0) != 0.0) add(Section.BRAKES, "В справке ВУ-45 осей ${shoes.totalAxles.toInt()}, а в поезде ${e.axles}")
        return result
    }

    private fun energy(e: RouteEntry, add: (String) -> Unit) {
        if (e.tractionMetersOk && e.tractionMeters.all { it == EnergyMeter() }) add("Не вписаны счётчики тяги")
        for ((name, meters) in listOf("Тяга" to e.tractionMeters.takeIf { e.tractionMetersOk }, "Рекуперация" to e.regenMeters.takeIf { e.regenMetersOk })) meters?.forEachIndexed { i, m ->
            when {
                m.isWrong -> add("$name ${i + 1}: сдано ${m.sdano} меньше, чем принято ${m.prinyato}")
                m.prinyato.isNotBlank() && m.sdano.isBlank() -> add("$name ${i + 1}: не вписано, сколько сдано")
                m.prinyato.isBlank() && m.sdano.isNotBlank() -> add("$name ${i + 1}: не вписано, сколько принято")
            }
        }
    }

    private fun journey(e: RouteEntry, add: (String) -> Unit) {
        if (e.stops.all { it == Stop() }) return add("Не вписано следование")
        val start = WorkTime.toMinutes(e.yavka)
        val work = e.workMinutes()
        var last = 0
        e.stops.forEachIndexed { i, stop ->
            if (stop == Stop()) return@forEachIndexed
            val place = LineStations.label(stop.place).ifBlank { "Остановка ${i + 1}" }
            if (stop.place.isBlank()) add("$place: не вписана станция или километр")
            // Строка с примечанием бывает и без времени: по какому пути ехали, кто дежурный.
            val isNote = listOf(stop.note, stop.warning, stop.comment).any { it.isNotBlank() }
            val needsArrival = stop.arrival.isBlank() && i > 0
            val needsDeparture = stop.departure.isBlank() && i < e.stops.lastIndex
            if (!isNote) when {
                stop.arrival.isBlank() && stop.departure.isBlank() -> add("$place: нет времени")
                needsArrival -> add("$place: нет прибытия")
                needsDeparture -> add("$place: нет отправления")
            }
            if ((stop.idleMinutes() ?: 0) > TOO_LONG_STOP) return@forEachIndexed add("$place: отправление ${stop.departure} раньше прибытия ${stop.arrival}")
            if (start == null) return@forEachIndexed
            for (time in listOf(stop.arrival, stop.departure)) {
                val at = (WorkTime.toMinutes(time) ?: continue) - start
                val passed = at.mod(24 * 60)
                when {
                    work != null && passed > work -> { add("$place: $time — не между явкой и сдачей"); return@forEachIndexed }
                    passed < last -> { add("$place: $time — раньше, чем на прошлой остановке"); return@forEachIndexed }
                    else -> last = passed
                }
            }
        }
    }

    /** Разделы, в которых всё нужное уже вписано: на их кнопках галочка. */
    fun filled(e: RouteEntry): Set<Section> {
        val wrong = problems(e).map { it.section }.toSet()
        return Section.values().filter { it !in wrong && hasData(e, it) }.toSet()
    }

    private fun hasData(e: RouteEntry, section: Section): Boolean = when (section) {
        Section.TIME -> e.yavka.isNotBlank()
        Section.TRAIN -> e.trainNumber.isNotBlank()
        Section.ENERGY -> !e.tractionMetersOk || e.tractionMeters.any { it != EnergyMeter() }
        Section.JOURNEY -> e.stops.any { it != Stop() }
        Section.PASSENGER -> e.passengerTrips.isNotEmpty()
        Section.ORDERS -> e.orders.isNotEmpty() || e.notes.isNotBlank()
        Section.TRACTION -> e.tractionLegs.isNotEmpty()
        Section.MANEUVERS -> e.maneuvers.isNotEmpty()
        Section.BRAKES -> e.brakeShoeTotals().totalAxles > 0
        Section.DOCUMENTS -> e.documents.isNotEmpty()
        Section.BRAKE_TESTS -> e.brakeTests.any { it.km.isNotBlank() }
        Section.RESTRICTIONS -> e.speedRestrictions.isNotEmpty()
        Section.PRINT -> e.assistantDriver.isNotBlank()
    }
}
