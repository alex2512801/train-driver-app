package ru.traindriver.routes.route

import kotlin.math.max

/** Сводная за месяц — лист "Итог" маршрутного листа: строка на поездку, внизу суммы.
 *  [all] — все маршруты: поездка могла начаться в прошлом месяце. [month] — "2026-09". */
class MonthSummary(all: List<RouteEntry>, month: String, table: EnergyNormTable) {

    /** Столбец; у соседних столбцов с одной [group] общий заголовок. */
    class Column(val group: String, val title: String, val cells: List<String>, val total: String = "")

    /** Одно плечо (одна запись маршрута) и то, что считается по нескольким плечам до возвращения домой. */
    class Leg(val route: RouteEntry, month: String, table: EnergyNormTable) {
        /** Сколько от поездки пришлось на этот месяц; null — поездка целиком в другом. */
        val part: MonthSplit.Part? = MonthSplit.part(route, month)
        /** Электроэнергия переходной поездки считается только в одном из месяцев. */
        val isMain: Boolean = MonthSplit.mainMonth(route) == month
        val energy: EnergyResult by lazy { EnergyNorm.calculate(route, table) }
        /** Начало и конец в минутах московского времени; null — времени не хватает. */
        val span: Pair<Long, Long>? = spanOf(route)
        val endsAtHome: Boolean = RouteWorkbook.endsAtHome(route)
        /** Поездка с временем этого месяца: у переходной сдача или явка в 18:00. */
        val shown: RouteEntry = if (part == null) route else MonthSplit.piece(route, month)
        val startsHere: Boolean = MonthSplit.parts(route).first().month == month
        val endsHere: Boolean = MonthSplit.endsIn(route, month)
        /** Отдых в пункте оборота перед этим плечом. */
        var restBefore: Int? = null
        /** Фактический отдых до следующей явки, в обороте или дома; null — следующей поездки ещё нет. */
        var restAfter: Int? = null
        /** Дальше — только у плеча, которым поездка закончилась. Все её плечи от выезда из дома: */
        var tripRoutes: List<RouteEntry> = emptyList()
        var tripMinutes: Int? = null
        var turnaroundRest: Int? = null
        var homeRest: Int? = null
        var homeRestWithDayOff: Int? = null
        var nights: Int? = null
        /** До какого времени самое меньшее отдыхать, минуты московского времени. */
        var restUntil: Long? = null
    }

    private val chain: List<Leg> = all
        .sortedWith(compareBy({ Math.floorDiv(MoscowTime.wallClock(it.dateMillis), DAY * 60_000) }, { it.yavka.ifBlank { it.passengerTrips.firstOrNull()?.yavka ?: "" }.ifBlank { "99" } }, { it.id }))
        .map { Leg(it, month, table) }

    fun leg(id: Long): Leg? = chain.find { it.route.id == id }

    val legs: List<Leg> = chain.filter { it.part != null }

    init {
        chain.zipWithNext { leg, next -> leg.restAfter = leg.span?.second?.let { end -> next.span?.first?.minus(end)?.toInt()?.takeIf { it >= 0 } } }
        var trip = mutableListOf<Leg>()
        for (leg in chain) {
            // Выехал из дома — прошлая поездка закончилась, даже если возвращение не записано.
            if (startsAtHome(leg.route)) trip = mutableListOf()
            val previous = trip.lastOrNull()
            leg.restBefore = previous?.span?.second?.let { end -> leg.span?.first?.minus(end)?.toInt()?.takeIf { it >= 0 } }
            trip.add(leg)
            if (leg.endsAtHome) {
                finish(trip)
                trip = mutableListOf()
            }
        }
    }

    /** Домашний отдых: рабочее время поездки х 2,61 минус отдых в обороте, но не меньше 16 часов
     *  (с выходным — ещё сутки, не меньше 48 часов). */
    private fun finish(trip: List<Leg>) {
        val last = trip.last()
        last.tripRoutes = trip.map { it.route }
        val rests = trip.drop(1).map { it.restBefore ?: return }
        val work = trip.sumOf { TripTime.totalMinutes(it.route) ?: return }
        val start = trip.first().span?.first ?: return
        val end = last.span?.second ?: return
        last.tripMinutes = work
        if (rests.isNotEmpty()) last.turnaroundRest = rests.sum()
        val rest = Math.round(work * REST_FACTOR).toInt() - rests.sum()
        last.homeRest = max(rest, 16 * 60)
        last.homeRestWithDayOff = max(rest + DAY.toInt(), 48 * 60)
        // Сдача ровно в 18:00 — уже ночь, а явка ровно в 23:00 — ещё нет.
        val nights = (if (start.mod(DAY) < NIGHT) 1 else 0) + (if (end.mod(DAY) >= EVENING) 1 else 0) + (end.floorDiv(DAY) - start.floorDiv(DAY)).toInt() - 1
        last.nights = nights
        val endDay = end.floorDiv(DAY) * DAY
        // Не меньше 16 часов, а после двух ночей подряд — ещё и до конца следующей ночи (ночь — 18:00-23:00).
        val afterNight = endDay + NIGHT + if (end.mod(DAY) >= EVENING) DAY else 0
        last.restUntil = if (nights < 2) end + 16 * 60 else max(end + 16 * 60, afterNight)
    }

    fun columns(): List<Column> {
        fun column(group: String, title: String, total: String = "", cell: (Leg) -> String) = Column(group, title, legs.map(cell), total)
        fun route(group: String, title: String, cell: (RouteEntry) -> String) = column(group, title) { cell(it.shown) }
        fun minutes(group: String, title: String, sum: Boolean = false, cell: (Leg) -> Int?) =
            column(group, title, if (sum) WorkTime.format(legs.sumOf { cell(it) ?: 0 }) else "") { leg -> cell(leg)?.let { WorkTime.format(it) } ?: "" }
        fun energy(title: String, cell: (EnergyResult) -> Double?) =
            column("Электроэнергия", title, legs.filter { it.isMain }.mapNotNull { cell(it.energy) }.let { if (it.isEmpty()) "" else EnergyNorm.number(it.sum()) }) { leg -> if (leg.isMain) cell(leg.energy)?.let { EnergyNorm.number(it) } ?: "" else "" }
        fun yesNo(value: Boolean) = if (value) "да" else "нет"
        fun hasTrain(e: RouteEntry) = e.trainNumber.isNotBlank() || e.locoNumber.isNotBlank()

        val columns = mutableListOf(
            route("", "Явка") { it.yavka }, route("", "Сдача") { it.sdachaFinal },
            route("Направление", "от") { if (it.byStations) it.fromStation else it.fromKm }, route("Направление", "до") { if (it.byStations) it.toStation else it.toKm },
            route("", "Серия лок-ва") { it.locoSeries }, route("", "№ лок-ва") { it.locoNumber }, route("", "Депо приписки") { it.depotAssignment },
            route("", "№ поезда") { it.trainNumber }, route("", "Вес") { it.bruttoT }, route("", "Осей") { it.axles }, route("", "Усл. дл.") { it.condLength },
            route("", "Отпр.") { it.firstDeparture() ?: "" }, route("", "Приб.") { it.lastArrival() ?: "" },
            route("", "Тех. скорость") { e -> TripTime.technicalSpeed(e)?.let { EnergyNorm.number(it, 1) } ?: "" },
            minutes("", "На работе", sum = true) { it.part?.work }
        )
        val rides = legs.maxOfOrNull { it.shown.passengerTrips.size } ?: 0
        for (i in 0 until rides) {
            val group = if (rides == 1) "Следование пассажиром" else "Следование пассажиром ${i + 1}"
            fun ride(title: String, cell: (PassengerTrip) -> String) = route(group, title) { e -> e.passengerTrips.getOrNull(i)?.let(cell) ?: "" }
            columns += listOf(
                ride("Явка") { it.yavka }, ride("Сдача") { it.sdacha }, ride("№ поезда") { if (it.vehicle == RouteEntry.VEHICLE_CAR) RouteWorkbook.CAR else it.trainNumber },
                ride("Отпр.") { it.departure }, ride("Приб.") { it.arrival }, ride("от") { it.from }, ride("до") { it.to }
            )
        }
        if (rides > 0) columns += minutes("", "Итого пассаж.", sum = true) { it.part?.passenger }
        columns += listOf(
            minutes("", "Ночные", sum = true) { it.part?.night },
            energy("тяга") { it.traction }, energy("рекуперация") { result -> result.regen.takeIf { result.traction != null } }, energy("факт") { it.fact }, energy("норма") { it.norm }, energy(SAVING) { it.saving },
            column("Электроэнергия", "испр. эл. сч.") { if (it.isMain && hasTrain(it.route)) yesNo(it.route.tractionMetersOk) else "" },
            route("", "Длин. / тяж.") { if (hasTrain(it)) yesNo(TripTime.isHeavyOrLong(it)) else "" },
            column("", "Окончание поездки") { yesNo(it.endsHere && it.endsAtHome) },
            route("", "Помощник") { RouteWorkbook.assistant(it) },
            minutes("Расчёт отдыха", "в обороте") { leg -> leg.restBefore.takeIf { leg.startsHere } }, minutes("Расчёт отдыха", "в обороте за поездку") { leg -> leg.turnaroundRest.takeIf { leg.endsHere } },
            minutes("Рабочее время", "за плечо", sum = true) { it.part?.total }, minutes("Рабочее время", "за поездку") { leg -> leg.tripMinutes.takeIf { leg.endsHere } },
            minutes("Домашний отдых 2,61", "без вых.") { leg -> leg.homeRest.takeIf { leg.endsHere } }, minutes("Домашний отдых 2,61", "с вых.") { leg -> leg.homeRestWithDayOff.takeIf { leg.endsHere } },
            column("Домашний отдых 2,61", "ночей") { leg -> leg.nights?.takeIf { leg.endsHere }?.toString() ?: "" },
            column("Домашний отдых 2,61", "отдыхать не меньше чем до") { leg -> leg.restUntil?.takeIf { leg.endsHere }?.let { dayAndTime(it) } ?: "" }
        )
        return columns
    }

    /** Чего в суммах нет: без этого норма, факт и экономия внизу таблицы не сойдутся между собой. */
    fun note(): String {
        val lines = mutableListOf("Время московское. Норма — по таблице норм: серия, участок, нагрузка на ось.")
        for (leg in legs) MonthSplit.label(leg.route)?.let {
            lines.add("Переходная ${MoscowTime.format("dd.MM").format(leg.route.dateMillis)}: $it. Здесь только время этого месяца (граница — 18:00), электроэнергия вся в ${if (leg.isMain) "этом" else "другом"} месяце.")
        }
        val own = legs.filter { it.isMain }
        val counted = own.count { it.energy.saving != null }
        if (counted < own.size) lines.add("Экономия / пережог — по $counted из ${own.size} поездок: у остальных нет нормы или верных показаний счётчиков.")
        return lines.joinToString("\n")
    }

    companion object {
        const val SAVING = "экон. / пережог"
        private const val REST_FACTOR = 2.61
        private const val DAY = 24 * 60L
        private const val EVENING = 18 * 60L
        private const val NIGHT = 23 * 60L

        private fun startsAtHome(e: RouteEntry) = e.fromStation == RouteWorkbook.HOME || e.passengerTrips.any { it.from == RouteWorkbook.HOME }

        fun dayAndTime(minutes: Long): String =
            java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(minutes * 60_000)

        /** null — у поезда или у какого-то следования не хватает времени. */
        private fun spanOf(e: RouteEntry): Pair<Long, Long>? {
            val all = MonthSplit.intervals(e)
            val expected = e.passengerTrips.size + if (e.yavka.isNotBlank() || e.sdachaFinal.isNotBlank()) 1 else 0
            return if (all.isEmpty() || all.size < expected) null else all.minOf { it.start } to all.maxOf { it.end }
        }
    }
}
