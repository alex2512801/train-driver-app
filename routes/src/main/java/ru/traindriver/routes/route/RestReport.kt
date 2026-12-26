package ru.traindriver.routes.route

import ru.traindriver.routes.route.EmmReport.Card
import ru.traindriver.routes.route.EmmReport.Line

/** Раздел "Отдых" — блок "Отдых" маршрутного листа: после плеча в пункт оборота 50-100 %
 *  отработанного, после возвращения домой — отдых по 2,61 и минимальный. */
object RestReport {
    private const val SHORTEST = 3 * 60

    /** 50 %: после плеча короче шести часов — три часа. */
    fun half(work: Int): Int = if (work < 2 * SHORTEST) SHORTEST else work / 2

    /** 100 %: столько же, сколько отработано, но не меньше трёх часов. */
    fun full(work: Int): Int = work.coerceAtLeast(SHORTEST)

    fun card(leg: MonthSummary.Leg): Card {
        val end = leg.span?.second
        val work = TripTime.totalMinutes(leg.route)
        val title = "${MoscowTime.format("dd.MM").format(leg.route.dateMillis)}: " + if (leg.endsAtHome) "отдых дома" else "отдых в пункте оборота"
        if (end == null || work == null) return Card(title, listOf(Line("Не посчитан", "нет явки или сдачи")))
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
        val rest = leg.homeRest ?: return Card(title, listOf(Line("Не посчитан", "нет времени в одной из записей поездки")))
        val restUntil = leg.restUntil!!
        return Card(title, listOfNotNull(
            Line("Отработано", WorkTime.format(leg.tripMinutes!!)),
            leg.turnaroundRest?.let { Line("В обороте", WorkTime.format(it)) },
            Line("Без выходного", until(rest)),
            Line("С выходным", until(leg.homeRestWithDayOff!!)),
            Line("Минимальный", until((restUntil - end).toInt())),
            Line("Ночей", "${leg.nights}"),
            fact?.let { Line("Фактически", WorkTime.format(it) + if (end + it < restUntil) " — меньше минимального!" else "") }
        ))
    }
}
