package ru.traindriver.routes.route

import ru.traindriver.routes.route.EmmReport.Card
import ru.traindriver.routes.route.EmmReport.Line

/** Раздел "Отдых" — блок "Отдых" маршрутного листа: после плеча в пункт оборота 50-100 %
 *  отработанного, после возвращения домой — отдых по 2,61 и минимальный. */
object RestReport {
    private const val SHORTEST = 3 * 60
    const val SIGNAL_BEFORE = 20

    /** 50 %: после плеча короче шести часов — три часа. */
    fun half(work: Int): Int = if (work < 2 * SHORTEST) SHORTEST else work / 2

    /** 100 %: столько же, сколько отработано, но не меньше трёх часов. */
    fun full(work: Int): Int = work.coerceAtLeast(SHORTEST)

    /** Сигнал о конце отдыха 100 % в пункте оборота: когда подать и когда отдых закончится, минуты московского времени. */
    class Signal(val at: Long, val end: Long)

    /** После последней поездки; null — она закончилась дома, не закончилась или времени не хватает. */
    fun signal(routes: List<RouteEntry>): Signal? {
        // Новый маршрут, в котором ещё нет явки, отдых не прерывает.
        val last = routes.filter { e -> e.yavka.isNotBlank() || e.passengerTrips.any { it.yavka.isNotBlank() } }.sortedWith(WholeTrip.ORDER).lastOrNull() ?: return null
        if (RouteWorkbook.endsAtHome(last)) return null
        val end = (MonthSummary.spanOf(last)?.second ?: return null) + full(TripTime.totalMinutes(last) ?: return null)
        return Signal(end - SIGNAL_BEFORE, end)
    }

    fun card(leg: MonthSummary.Leg): Card {
        val end = leg.span?.second
        val work = TripTime.totalMinutes(leg.route)
        val title = "${MoscowTime.format("dd.MM").format(leg.route.dateMillis)}: " + if (leg.endsAtHome) "отдых дома" else "отдых в пункте оборота"
        if (end == null || work == null) return Card(title, listOf(Line("Не посчитан", "поставьте явку и сдачу")))
        fun until(minutes: Int) = "${WorkTime.format(minutes)}, до ${MonthSummary.dayAndTime(end + minutes)}"
        val fact = leg.restAfter
        if (!leg.endsAtHome) return Card(title, listOfNotNull(
            Line("Отработано", WorkTime.format(work)),
            Line("Отдых 50 %", until(half(work))),
            Line("Отдых 100 %", until(full(work))),
            fact?.let { Line("Фактически", if (it == 0) "без перерыва" else WorkTime.format(it) + when {
                it < half(work) -> " — меньше 50 %!"
                it > full(work) -> " — больше 100 %!"
                else -> " — норма"
            }) }
        ))
        val days = leg.tripRoutes.map { MoscowTime.format("dd.MM").format(it.dateMillis) }
        val rest = leg.homeRest ?: return Card(title, listOf(Line("Не посчитан", "проверьте явку и сдачу в маршрутах этой поездки: ${days.joinToString(", ")}")))
        val restUntil = leg.restUntil!!
        return Card(title, listOfNotNull(
            if (days.size > 1) Line("Маршруты поездки", days.joinToString(", ")) else null,
            Line("Отработано", WorkTime.format(leg.tripMinutes!!)),
            leg.turnaroundRest?.let { Line("В обороте", WorkTime.format(it)) },
            Line("2,61 без выходного", until(rest)),
            Line("2,61 с выходным", until(leg.homeRestWithDayOff!!)),
            Line("Минимальный", until((restUntil - end).toInt())),
            Line("Ночей", "${leg.nights}"),
            fact?.let { Line("Фактически", WorkTime.format(it) + if (end + it < restUntil) " — меньше минимального!" else "") }
        ))
    }
}
