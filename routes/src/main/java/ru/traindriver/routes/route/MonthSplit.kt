package ru.traindriver.routes.route

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

/** Поездка на стыке месяцев. Время в маршрутах московское, а месяц считают по читинскому: новый
 *  начинается в 18:00 по Москве последнего дня старого. Что до 18:00 — в старый месяц, что
 *  после — в новый. */
object MonthSplit {

    /** Доля поездки в одном месяце ("2026-09"), минуты. [work] и [passenger] — null, если такого
     *  времени в этом месяце нет. */
    data class Part(val month: String, val work: Int?, val passenger: Int?, val night: Int) {
        val total: Int? get() = if (work == null && passenger == null) null else (work ?: 0) + (passenger ?: 0)
    }

    /** Отрезок рабочего времени в минутах московского времени от начала отсчёта. */
    class Interval(val start: Long, val end: Long, val isPassenger: Boolean)

    /** Доли по порядку месяцев; у обычной поездки она одна. */
    fun parts(e: RouteEntry): List<Part> {
        val pieces = intervals(e).flatMap { cut(it) }
        if (pieces.isEmpty()) return listOf(Part(monthOf(startOf(e)), null, null, 0))
        return pieces.groupBy { monthOf(it.start) }.toSortedMap().map { (month, list) ->
            fun minutes(passenger: Boolean) = list.filter { it.isPassenger == passenger }.takeIf { it.isNotEmpty() }?.sumOf { (it.end - it.start).toInt() }
            Part(month, minutes(false), minutes(true), list.sumOf { night(it) })
        }
    }

    fun part(e: RouteEntry, month: String): Part? = parts(e).find { it.month == month }

    fun isSplit(e: RouteEntry): Boolean = parts(e).size > 1

    /** В каком месяце считать то, что не делится: электроэнергию, скорость, саму поездку. Это
     *  месяц, в котором принят поезд, а без поезда — начато следование. */
    fun mainMonth(e: RouteEntry): String {
        val all = intervals(e)
        return monthOf((all.find { !it.isPassenger } ?: all.minByOrNull { it.start })?.start ?: startOf(e))
    }

    /** "сентябрь 5:20, октябрь 3:10" — null, если поездка целиком в одном месяце. */
    fun label(e: RouteEntry): String? = parts(e).takeIf { it.size > 1 }?.joinToString(", ") { "${title(it.month).lowercase()} ${WorkTime.format(it.total ?: 0)}" }

    /** "2026-09" — "Сентябрь". */
    fun title(month: String): String =
        MoscowTime.format("LLLL").format(MoscowTime.withDate(0, month.take(4).toInt(), month.takeLast(2).toInt() - 1, 1)).replaceFirstChar { it.uppercase() }

    /** Поезд и следования пассажиром подряд: пассажиром едут либо до него, либо после — смотря
     *  где разрыв по времени меньше. Без явки или сдачи отрезка нет. */
    fun intervals(e: RouteEntry): List<Interval> {
        val day = dayOf(e)
        val result = mutableListOf<Interval>()
        val start = WorkTime.toMinutes(e.yavka)
        val work = e.workMinutes()
        if (start != null && work != null) result.add(Interval(day + start, day + start + work, false))
        for (ride in e.passengerTrips) {
            val rideStart = WorkTime.toMinutes(ride.yavka)?.toLong() ?: continue
            val length = ride.minutes() ?: continue
            if (result.isEmpty()) {
                result.add(Interval(day + rideStart, day + rideStart + length, true))
                continue
            }
            val from = result.minOf { it.start }
            val to = result.maxOf { it.end }
            val before = (from - rideStart - length).mod(DAY)
            val after = (rideStart - to).mod(DAY)
            val at = if (before < after) from - before - length else to + after
            result.add(Interval(at, at + length, true))
        }
        return result
    }

    private fun dayOf(e: RouteEntry) = Math.floorDiv(MoscowTime.wallClock(e.dateMillis), DAY * 60_000) * DAY

    private fun startOf(e: RouteEntry): Long =
        dayOf(e) + (WorkTime.toMinutes(e.yavka) ?: e.passengerTrips.firstNotNullOfOrNull { WorkTime.toMinutes(it.yavka) } ?: 0)

    private fun cut(whole: Interval): List<Interval> {
        val border = nextMonth(whole.start)
        return if (whole.end <= border) listOf(whole)
        else listOf(Interval(whole.start, border, whole.isPassenger), Interval(border, whole.end, whole.isPassenger))
    }

    private fun night(piece: Interval): Int {
        val day = Math.floorDiv(piece.start, DAY) * DAY
        return (0..1).sumOf { i -> max(0, min(piece.end, day + (i + 1) * DAY) - max(piece.start, day + i * DAY + NIGHT_START)) }.toInt()
    }

    private fun chita(moscowMinutes: Long) = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = (moscowMinutes + CHITA_AHEAD) * 60_000 }

    private fun monthOf(moscowMinutes: Long): String = chita(moscowMinutes).let { "%04d-%02d".format(it[Calendar.YEAR], it[Calendar.MONTH] + 1) }

    /** Полночь по Чите первого числа следующего месяца — в минутах московского времени. */
    private fun nextMonth(moscowMinutes: Long): Long = chita(moscowMinutes).run {
        val year = get(Calendar.YEAR)
        val month = get(Calendar.MONTH)
        clear()
        set(year, month + 1, 1)
        timeInMillis / 60_000 - CHITA_AHEAD
    }

    private const val DAY = 24 * 60L
    private const val NIGHT_START = 16 * 60L
    private const val CHITA_AHEAD = 6 * 60L
}
