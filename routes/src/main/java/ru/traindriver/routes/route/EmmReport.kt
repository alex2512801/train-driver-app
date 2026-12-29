package ru.traindriver.routes.route

/** Раздел "Данные для ЭММ": поездка в том порядке, в каком её вносят в электронный маршрут
 *  машиниста на рабочем компьютере. Только показывает, менять здесь нечего. */
object EmmReport {

    class Section(val title: String, val cards: List<Card>)

    /** Одна рамка: секция электровоза, следование пассажиром, станция. [columns] — названия двух столбцов, если в строках по два значения. */
    class Card(val title: String, val lines: List<Line>, val columns: Pair<String, String>? = null, val stops: List<StopLine> = emptyList())

    /** Одна стоянка в рамке станции: на самой станции или на перегоне за ней. Пусто — не заполнено, null — времени здесь и не бывает.
     *  [between] — на перегоне. */
    data class StopLine(val place: String, val arrival: String?, val departure: String?, val idle: String?, val between: Boolean = false)

    /** Пустое [value] — не заполнено; [second] — значение второго столбца, см. [Card.columns]. */
    data class Line(val label: String, val value: String, val second: String = "")

    fun sections(e: RouteEntry): List<Section> {
        val sections = mutableListOf<Section>()
        // Маршрут, где только ехали пассажиром, электровоза и следования не имеет.
        val hasTrain = e.passengerTrips.isEmpty() || listOf(e.yavka, e.sdachaFinal, e.locoSeries, e.locoNumber).any { it.isNotBlank() } || e.stops.isNotEmpty()
        if (hasTrain) {
            sections.add(Section("МАРШРУТ", listOf(route(e))))
            sections.add(Section("ВРЕМЯ", listOf(times(e))))
            sections.add(Section("ЭЛЕКТРОВОЗ", listOf(Card("", listOfNotNull(
                Line("Серия", withCode(e.locoSeries, LocomotiveTable.emmCode(e.locoSeries))), Line("Номер", e.locoNumber), Line("Депо приписки", withCode(depotName(e.depotAssignment), depotCode(e.depotAssignment))),
                railway(e.depotAssignment)?.let { Line("Железная дорога", it.name) }
            )))))
            // В ЭММ это обычно подставляется само, здесь — чтобы сверить.
            sections.add(Section("ПОЕЗД (ДЛЯ ПРОВЕРКИ)", e.compositions().mapIndexed { i, train ->
                val title = if (e.trainChanges.isEmpty()) "" else if (i == 0) "Отправились" else "После изменения: ${LineStations.label(e.trainChanges[i - 1].place).ifBlank { "станция не указана" }}"
                Card(title, listOf(
                    Line("Номер поезда", train.trainNumber), Line("Вес нетто", train.nettoT), Line("Вес брутто", train.bruttoT),
                    Line("Оси", train.axles), Line("Условная длина", train.condLength)
                ))
            }))
            sections.add(Section("ЭЛЕКТРОЭНЕРГИЯ", meters(e)))
        }
        if (e.passengerTrips.isNotEmpty()) sections.add(Section("ЕЗДА ПАССАЖИРОМ", passenger(e)))
        if (hasTrain) sections.add(Section("ВСЕГО ЗА ПОЕЗДКУ", listOf(Card("", listOf(
            Line("Ограничений скорости", "${e.speedRestrictions.count { it.place.isNotBlank() }}"),
            Line("Боковых путей", "${e.stops.count { it.sideTrack }}")
        )))))
        if (hasTrain) sections.add(Section("МАРШРУТ СЛЕДОВАНИЯ", stations(e)))
        return sections
    }

    private fun route(e: RouteEntry): Card {
        val lines = mutableListOf(
            Line("Откуда", LineStations.label(e.fromStation)),
            Line("Куда", LineStations.label(e.toStation)),
            Line("Направление", when (e.isEven()) {
                true -> "чётное"
                false -> "нечётное"
                null -> ""
            })
        )
        e.lineBranch()?.let { lines.add(Line("Восток или юг", it.lowercase())) }
        return Card("", lines)
    }

    /** "ТЧЭ-3 Чита Заб ж.д." -> "ТЧЭ-3 Чита": дорога стоит отдельной строкой. */
    private fun depotName(depot: String): String =
        if (railway(depot) == null) depot.trim() else depot.replace(RAILWAY, "").trim()

    /** Полное название дороги; незнакомое сокращение остаётся в названии депо как записано. */
    private fun railway(depot: String): Railway? =
        RAILWAY.find(depot)?.let { RAILWAYS[it.groupValues[1].lowercase()] }

    /** Код депо: две цифры дороги и две цифры номера, "ТЧЭ-3 Чита Заб ж.д." — 9403. */
    internal fun depotCode(depot: String): String? {
        val number = DEPOT_NUMBER.find(depot)?.groupValues?.get(1) ?: return null
        return railway(depot)?.let { it.code + number.padStart(2, '0') }
    }

    private fun withCode(name: String, code: String?) = if (code == null) name else "$name ($code)"

    private fun times(e: RouteEntry): Card {
        val day = MoscowTime.format("dd.MM.yyyy")
        val start = WorkTime.toMinutes(e.yavka)
        val work = e.workMinutes()
        val nextDay = start != null && work != null && start + work >= 24 * 60
        fun withDay(time: String, next: Boolean) = if (time.isBlank()) "" else "${day.format(if (next) MoscowTime.shiftDays(e.dateMillis, 1) else e.dateMillis)}  $time"
        return Card("", listOf(
            Line("Явка", withDay(e.yavka, false)),
            Line("Приёмка, начало", e.priemkaStart), Line("Приёмка, конец", e.priemkaEnd),
            Line("Сдача предыдущей бригады", e.sdachaPrevCrew),
            Line("КП, выход", e.kpVyhod), Line("КП, заход", e.kpZahod),
            Line("Сдача, начало", e.sdachaStart), Line("Сдача, конец", e.sdachaEnd),
            Line("Сдача окончательная", withDay(e.sdachaFinal, nextDay))
        ))
    }

    private fun meters(e: RouteEntry): List<Card> {
        val none = EnergyMeter()
        fun used(list: List<EnergyMeter>) = list.indexOfLast { it != none } + 1
        val count = maxOf(used(e.tractionMeters), used(e.regenMeters), 1)
        val traction = "Тяга" + if (e.tractionMetersOk) "" else " (неисправен)"
        val regen = "Рекуперация" + if (e.regenMetersOk) "" else " (неисправен)"
        return (0 until count).map { i ->
            val burned = e.tractionMeters.getOrNull(i) ?: none
            val returned = e.regenMeters.getOrNull(i) ?: none
            Card("Секция ${i + 1}", listOf(
                Line(traction, burned.prinyato, burned.sdano), Line(regen, returned.prinyato, returned.sdano)
            ), columns = "Принял" to "Сдал")
        }
    }

    private fun passenger(e: RouteEntry): List<Card> = e.passengerTrips.mapIndexed { i, ride ->
        Card(if (e.passengerTrips.size > 1) "Поездка ${i + 1}" else "", listOf(
            Line("Поезд №", if (ride.vehicle == RouteEntry.VEHICLE_CAR) RouteWorkbook.CAR else ride.trainNumber),
            Line("Станция отправления", ride.from), Line("Время отправления", ride.departure),
            Line("Станция прибытия", ride.to), Line("Время прибытия", ride.arrival)
        ))
    }

    /** Рамка станции; [station] = null — к какой станции относится, непонятно. */
    private class Place(val title: String, val progress: Double?, val station: String?) {
        val stops = mutableListOf<StopLine>()
        val lines = mutableListOf<Line>()
    }

    private fun stations(e: RouteEntry): List<Card> {
        val even = e.isEven()
        val branch = e.lineBranch()
        fun progress(place: String): Double? {
            if (even == null) return null
            val km = LineStations.kmOf(if (LineStations.section(place) == null) place else LineStations.previousStation(place, even, branch) ?: return null) ?: return null
            return (if (even) km.toDouble() else -km.toDouble()) - if (LineStations.isEntrySignal(place)) 0.5 else 0.0
        }

        val unknownStation = "К какой станции — непонятно: " + if (even == null) "укажите откуда и куда в разделе 1" else "выберите восток или юг в разделе 1"
        val stops = e.stops.filter { it.place.isNotBlank() || it.arrival.isNotBlank() || it.departure.isNotBlank() }
        val route = e.copy(stops = stops)
        val places = mutableListOf<Place>()
        fun isBetween(stop: Stop) = LineStations.isKm(stop.place) || LineStations.isEntrySignal(stop.place) || LineStations.section(stop.place) != null
        // Стоянки на перегоне идут под станцией, которую перед ними проехали.
        val placeOf = stops.mapIndexed { i, stop ->
            val between = isBetween(stop)
            val station = if (between) even?.let { LineStations.previousStation(stop.place, it, branch) } else stop.place.trim()
            val title = station?.ifEmpty { "Станция не указана" } ?: unknownStation
            val place = places.lastOrNull()?.takeIf { it.title == title || station != null && LineStations.isSame(it.station ?: "", station) }
                ?: Place(title, station?.let { progress(it) }, station).also { places.add(it) }
            val name = if (between) LineStations.label(stop.place.trim()) else "станция"
            // Станцию по боковому пути могли пройти и без остановки.
            val passed = i in 1 until stops.lastIndex && stop.arrival.isBlank() && stop.departure.isBlank()
            if (!passed) place.stops.add(StopLine(
                name, stop.arrival.takeIf { it.isNotBlank() || i > 0 }, stop.departure.takeIf { it.isNotBlank() || i < stops.lastIndex },
                stop.idleMinutes()?.let { WorkTime.formatIdle(it) }, between
            ))
            if (stop.sideTrack) place.lines.add(Line("Боковой путь" + if (between) ", $name" else "", track(stop.note)))
            place
        }

        // Манёвры — к той стоянке на станции, во время которой они были.
        val extra = mutableListOf<Pair<Int, Place>>()
        for (m in e.maneuvers.filter { it.minutes() != null }) {
            val position = route.maneuverPosition(m)
            val here = stops.indices.filter { !isBetween(stops[it]) && LineStations.isSame(stops[it].place, m.station) }
            val line = Line("Маневровая работа", "${m.minutes()} мин")
            val at = if (position - 1 in here || m.station.isBlank() && position > 0) position - 1 else here.lastOrNull()
            if (at != null) placeOf[at].lines.add(line)
            else extra.add(position to Place(m.station.ifBlank { "Станция не указана" }, progress(m.station), m.station).apply { lines.add(line) })
        }
        for ((position, place) in extra.reversed()) {
            val before = placeOf.getOrNull(position - 1)
            places.add(if (before == null) 0 else places.indexOf(before) + 1, place)
        }

        // Предупреждения — к своей станции, на перегоне — к предыдущей по ходу.
        val unknown = mutableListOf<SpeedRestriction>()
        val byStation = linkedMapOf<String, MutableList<SpeedRestriction>>()
        for (r in e.speedRestrictions.filter { it.place.isNotBlank() }) {
            val isStation = r.place.trim().toIntOrNull() == null && !LineStations.isEntrySignal(r.place)
            val station = if (isStation) r.place.trim() else even?.let { LineStations.previousStation(r.place, it, branch) }
            if (station == null) unknown.add(r)
            else byStation.getOrPut(byStation.keys.find { LineStations.isSame(it, station) } ?: station) { mutableListOf() }.add(r)
        }
        for ((station, list) in byStation) {
            val lines = warnings(list)
            val stop = places.find { LineStations.isSame(it.station ?: "", station) }
            if (stop != null) {
                stop.lines.addAll(lines)
                continue
            }
            val own = progress(station)
            val at = places.indexOfFirst { place -> own != null && place.progress != null && place.progress > own }
            places.add(if (at < 0) places.size else at, Place(station, own, station).apply { this.lines.addAll(lines) })
        }
        if (unknown.isNotEmpty()) {
            val place = places.lastOrNull { it.title == unknownStation } ?: Place(unknownStation, null, null).also { places.add(it) }
            place.lines.addAll(warnings(unknown))
        }
        return places.map { Card(it.title, it.lines, stops = it.stops) }
    }

    private fun warnings(list: List<SpeedRestriction>): List<Line> =
        listOf(Line("Предупреждений", "${list.size}")) + list.map { r ->
            Line("   " + LineStations.label(r.place.trim()), if (r.speed.isBlank()) "" else "${r.speed} км/ч")
        }

    /** "114 путь прот. до М117" — "114"; без слова "путь" — примечание целиком. */
    private fun track(note: String): String = TRACK.find(note)?.groupValues?.get(1)?.trim() ?: note.trim()

    private val RAILWAY = Regex("\\s+(\\S+)\\s+ж\\.?\\s*д\\.?\\s*$", RegexOption.IGNORE_CASE)
    private val DEPOT_NUMBER = Regex("^\\s*ТЧ[А-Я]*[\\s-]*(\\d{1,2})(?!\\d)", RegexOption.IGNORE_CASE)

    private class Railway(val name: String, val code: String)
    private val RAILWAYS = mapOf(
        "заб" to Railway("Забайкальская", "94"), "в-с" to Railway("Восточно-Сибирская", "92"), "кяр" to Railway("Красноярская", "88"),
        "д-в" to Railway("Дальневосточная", "96"), "ю-у" to Railway("Южно-Уральская", "80")
    )
    private val TRACK = Regex("(\\d+\\s?[А-Яа-яЁё]?)\\s*путь")
}
