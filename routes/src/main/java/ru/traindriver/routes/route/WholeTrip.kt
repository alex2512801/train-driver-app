package ru.traindriver.routes.route

/** Поездка целиком: от выезда из дома до возвращения в основное депо, в ней одно, два или три
 *  направления — столько же записей маршрута. [finished] = false — ещё не вернулся. */
class WholeTrip(val legs: List<RouteEntry>, val finished: Boolean) {

    /** Месяц, в котором поездка закончилась: в нём её и считают. */
    val endMonth: String = MonthSplit.parts(legs.last()).last().month
    private val startMonth: String = MonthSplit.parts(legs.first()).first().month

    /** [folder] — месяц "2026-09" или год "2026". */
    private fun endsIn(folder: String) = finished && endMonth.startsWith(folder)

    /** Рабочее время всех направлений вместе с пассажиром; null — где-то не хватает явки или сдачи. */
    private fun minutes(): Int? = legs.sumOf { TripTime.totalMinutes(it) ?: return null }

    /** Заголовок поездки в списке месяца. */
    fun title(number: Int, month: String): String {
        val state = listOfNotNull(
            "началась в прошлом месяце".takeIf { startMonth < month },
            if (!finished) "ещё не окончена" else "закончилась в следующем месяце".takeIf { endMonth > month }
        )
        return "Поездка $number" + (if (state.isEmpty()) "" else ", ${state.joinToString(", ")}") +
            (minutes()?.takeIf { legs.size > 1 }?.let { "\nВсего рабочее время: ${WorkTime.format(it)}" } ?: "")
    }

    /** Часы за поездку: сначала всего, потом каждое направление; пока оно одно — только оно. */
    fun hours(): List<EmmReport.Card> {
        if (legs.size == 1) return listOf(card(legs.first(), "${way(legs.first())}, ${DAY.format(legs.first().dateMillis)}"))
        val missing = legs.count { TripTime.totalMinutes(it) == null }
        val all = EmmReport.Card(if (finished) "За всю поездку" else "За всю поездку, ещё не окончена", listOfNotNull(
            EmmReport.Line("Направлений", "${legs.size}"),
            EmmReport.Line("С поездом", WorkTime.format(legs.sumOf { it.workMinutes() ?: 0 })),
            EmmReport.Line("Пассажиром", WorkTime.format(legs.sumOf { it.passengerMinutes() ?: 0 })),
            EmmReport.Line(TOTAL, WorkTime.format(legs.sumOf { TripTime.totalMinutes(it) ?: 0 })),
            EmmReport.Line("Ночные", WorkTime.format(legs.sumOf { TripTime.nightMinutes(it) })),
            EmmReport.Line("Без явки или сдачи, не посчитано", "$missing").takeIf { missing > 0 }
        ))
        return listOf(all) + legs.mapIndexed { i, leg -> card(leg, "${i + 1}. ${way(leg)}, ${DAY.format(leg.dateMillis)}") }
    }

    private fun way(leg: RouteEntry): String = way(leg.fromStation, leg.toStation).ifEmpty { if (leg.passengerTrips.isEmpty()) "Маршрут" else "Пассажиром" }

    private fun way(from: String, to: String) = listOf(from, to).filter { it.isNotBlank() }.joinToString(" – ") { LineStations.label(it) }

    private fun card(e: RouteEntry, title: String): EmmReport.Card {
        val work = e.workMinutes()?.let { WorkTime.format(it) } ?: ""
        fun part(value: Boolean, kind: HourKind) = EmmReport.Line(kind.title, work).takeIf { value }
        return EmmReport.Card(title, listOf(EmmReport.Line("С поездом", work)) +
            e.passengerTrips.map { EmmReport.Line("Пассажиром ${way(it.from, it.to)}".trim(), it.minutes()?.let { time -> WorkTime.format(time) } ?: "") } +
            listOfNotNull(
                EmmReport.Line(TOTAL, TripTime.totalMinutes(e)?.let { WorkTime.format(it) } ?: ""),
                EmmReport.Line("Ночные", WorkTime.format(TripTime.nightMinutes(e))),
                part(TripTime.isHeavyOrLong(e), HourKind.HEAVY),
                part(TripTime.shoulder(e) == TripTime.Shoulder.OVER_250, HourKind.OVER_250),
                part(TripTime.shoulder(e) == TripTime.Shoulder.OVER_350, HourKind.OVER_350),
                part(TripTime.isReserve(e), HourKind.RESERVE),
                MonthSplit.label(e)?.let { EmmReport.Line("Переходная", it) }
            ))
    }

    companion object {
        const val TOTAL = "Всего"
        private val DAY = MoscowTime.format("dd.MM")
        val ORDER: Comparator<RouteEntry> = compareBy({ Math.floorDiv(MoscowTime.wallClock(it.dateMillis), DAY_MS) }, { it.yavka.ifBlank { it.passengerTrips.firstOrNull()?.yavka ?: "" }.ifBlank { "99" } }, { it.id })
        private const val DAY_MS = 86_400_000L

        private fun startsAtHome(e: RouteEntry) = e.fromStation == RouteWorkbook.HOME || e.passengerTrips.any { it.from == RouteWorkbook.HOME }

        /** [chain] — все записи по порядку. Выехал из дома — прошлая поездка закончилась, даже если
         *  возвращение не записано; но не когда машинист сам отметил, что она не окончена. */
        fun <T> group(chain: List<T>, route: (T) -> RouteEntry): List<List<T>> {
            val trips = mutableListOf<MutableList<T>>()
            var open = false
            var goesOn = false
            for (leg in chain) {
                if (!open || startsAtHome(route(leg)) && !goesOn) trips.add(mutableListOf())
                trips.last().add(leg)
                open = !RouteWorkbook.endsAtHome(route(leg))
                goesOn = route(leg).atHome == false
            }
            return trips
        }

        fun split(all: List<RouteEntry>): List<WholeTrip> {
            val trips = group(all.sortedWith(ORDER)) { it }
            return trips.mapIndexed { i, legs -> WholeTrip(legs, i < trips.lastIndex || RouteWorkbook.endsAtHome(legs.last())) }
        }

        /** Поездка, в которую входит [leg]. */
        fun of(leg: RouteEntry, all: List<RouteEntry>): WholeTrip = split(all).first { trip -> trip.legs.any { it.id == leg.id } }

        /** [trips] — все поездки, [legs] — направления, которые лежат в этой папке. */
        fun count(trips: List<WholeTrip>, folder: String, legs: List<RouteEntry>): String {
            val ids = legs.map { it.id }.toSet()
            val (ended, others) = trips.filter { trip -> trip.legs.any { it.id in ids } }.partition { it.endsIn(folder) }
            val (later, going) = others.partition { it.finished }
            return "Поездок: ${ended.size}, направлений: ${legs.size}" +
                (if (going.isEmpty()) "" else "\nЕщё не окончена: ${going.size}") +
                (if (later.isEmpty()) "" else "\nЗакончилась позже: ${later.size}")
        }
    }
}
