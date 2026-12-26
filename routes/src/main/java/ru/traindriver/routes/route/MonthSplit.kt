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

    /** Отрезок рабочего времени в минутах московского времени от начала отсчёта; [ride] — номер
     *  следования пассажиром, null — с поездом. */
    class Interval(val start: Long, val end: Long, val ride: Int?) {
        val isPassenger get() = ride != null
    }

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

    /** Поездка закончилась в этом месяце. */
    fun endsIn(e: RouteEntry, month: String): Boolean = parts(e).last().month == month

    /** Поездка, какой она записывается в месяц: в старом сдача в 18:00, в новом явка в 18:00,
     *  остальное то же самое. Счётчики — только в [mainMonth], чтобы расход не посчитать дважды. */
    fun piece(e: RouteEntry, month: String): RouteEntry {
        if (!isSplit(e)) return e
        val here = intervals(e).flatMap { cut(it) }.filter { monthOf(it.start) == month }.sortedBy { it.start }
        val full = intervals(e)
        fun times(piece: Interval, yavka: String, sdacha: String): Pair<String, String> {
            val whole = full.first { it.ride == piece.ride }
            return (if (piece.start == whole.start) yavka else BORDER) to (if (piece.end == whole.end) sdacha else BORDER)
        }
        val train = here.find { !it.isPassenger }
        val (yavka, sdacha) = train?.let { times(it, e.yavka, e.sdachaFinal) } ?: ("" to "")
        val rides = here.filter { it.isPassenger }.map { piece ->
            val ride = e.passengerTrips[piece.ride!!]
            times(piece, ride.yavka, ride.sdacha).let { ride.copy(yavka = it.first, sdacha = it.second) }
        }
        val dayShift = Math.floorDiv((train ?: here.first()).start, DAY) - dayOf(e) / DAY
        val main = mainMonth(e)
        val result = e.copy(
            dateMillis = MoscowTime.shiftDays(e.dateMillis, dayShift.toInt()), yavka = yavka, sdachaFinal = sdacha, passengerTrips = rides,
            notes = listOf("$MARK${label(e)} (электроэнергия — ${title(main).lowercase()})", e.notes).filter { it.isNotBlank() }.joinToString("\n")
        )
        return if (month == main) result else result.copy(tractionMeters = emptyList(), regenMeters = emptyList(), tractionMetersOk = false)
    }

    /** Из Excel пришла уже имеющаяся половина этой поездки. */
    fun isPieceOf(piece: RouteEntry, whole: RouteEntry): Boolean = isSplit(whole) && parts(whole).any { times(piece(whole, it.month)) == times(piece) }

    private fun times(e: RouteEntry) = listOf(MoscowTime.format("yyyyMMdd").format(e.dateMillis), e.yavka, e.sdachaFinal) + e.passengerTrips.flatMap { listOf(it.yavka, it.sdacha) }

    /** Собирает половины поездки, выгруженные в таблицы двух месяцев, обратно в одну; null — это
     *  не половины одной поездки. */
    fun join(one: RouteEntry, other: RouteEntry): RouteEntry? {
        val mark = MARK_LINE.find(one.notes) ?: return null
        if (mark.value != MARK_LINE.find(other.notes)?.value || one.trainNumber != other.trainNumber || one.locoNumber != other.locoNumber) return null
        val (first, second) = listOf(one, other).sortedBy { parts(it).first().month }
        if (parts(first).first().month == parts(second).first().month) return null
        val base = if (title(parts(first).first().month).lowercase() == mark.groupValues[1]) first else second
        val last = first.passengerTrips.lastOrNull()
        val next = second.passengerTrips.firstOrNull()
        val rides = if (last != null && next != null && last.sdacha == BORDER && next.yavka == BORDER && last.from == next.from && last.to == next.to)
            first.passengerTrips.dropLast(1) + last.copy(sdacha = next.sdacha) + second.passengerTrips.drop(1)
        else first.passengerTrips + second.passengerTrips
        return base.copy(
            dateMillis = (if (first.yavka.isBlank() && second.yavka.isNotBlank()) second else first).dateMillis,
            yavka = first.yavka.ifBlank { second.yavka }, sdachaFinal = second.sdachaFinal.ifBlank { first.sdachaFinal }, passengerTrips = rides,
            notes = base.notes.replace(mark.value, "").trim('\n', ' ', ';')
        )
    }

    /** Половина переходной поездки, прочитанная из таблицы. */
    fun isMarked(e: RouteEntry): Boolean = MARK_LINE.containsMatchIn(e.notes)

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
        if (start != null && work != null) result.add(Interval(day + start, day + start + work, null))
        for ((i, ride) in e.passengerTrips.withIndex()) {
            val rideStart = WorkTime.toMinutes(ride.yavka)?.toLong() ?: continue
            val length = ride.minutes() ?: continue
            if (result.isEmpty()) {
                result.add(Interval(day + rideStart, day + rideStart + length, i))
                continue
            }
            val from = result.minOf { it.start }
            val to = result.maxOf { it.end }
            val before = (from - rideStart - length).mod(DAY)
            val after = (rideStart - to).mod(DAY)
            val at = if (before < after) from - before - length else to + after
            result.add(Interval(at, at + length, i))
        }
        return result
    }

    private fun dayOf(e: RouteEntry) = Math.floorDiv(MoscowTime.wallClock(e.dateMillis), DAY * 60_000) * DAY

    private fun startOf(e: RouteEntry): Long =
        dayOf(e) + (WorkTime.toMinutes(e.yavka) ?: e.passengerTrips.firstNotNullOfOrNull { WorkTime.toMinutes(it.yavka) } ?: 0)

    private fun cut(whole: Interval): List<Interval> {
        val border = nextMonth(whole.start)
        return if (whole.end <= border) listOf(whole)
        else listOf(Interval(whole.start, border, whole.ride), Interval(border, whole.end, whole.ride))
    }

    private fun night(piece: Interval): Int {
        val day = Math.floorDiv(piece.start, DAY) * DAY
        return (0..1).sumOf { i -> max(0, min(piece.end, day + (i + 1) * DAY) - max(piece.start, day + i * DAY + NIGHT_START)) }.toInt()
    }

    /** Сколько отработано в праздники (по местному времени, как и граница месяца). */
    fun holidayMinutes(e: RouteEntry, month: String): Int = intervals(e).flatMap { cut(it) }.filter { monthOf(it.start) == month }.sumOf { piece ->
        val first = Math.floorDiv(piece.start + CHITA_AHEAD, DAY)
        (first..Math.floorDiv(piece.end + CHITA_AHEAD, DAY)).sumOf { day ->
            val from = day * DAY - CHITA_AHEAD
            val date = chita(from)
            if ((date[Calendar.MONTH] + 1) * 100 + date[Calendar.DAY_OF_MONTH] in HOLIDAYS) max(0, min(piece.end, from + DAY) - max(piece.start, from)).toInt() else 0
        }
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

    private const val BORDER = "18:00"
    private const val MARK = "переходная: "
    private val MARK_LINE = Regex("$MARK[а-я]+ \\d+:\\d\\d, [а-я]+ \\d+:\\d\\d \\(электроэнергия — ([а-я]+)\\)")
    private const val DAY = 24 * 60L
    /** Праздники статьи 112 ТК РФ: месяц и число. */
    private val HOLIDAYS = (101..108).toSet() + setOf(223, 308, 501, 509, 612, 1104)
    private const val NIGHT_START = 16 * 60L
    private const val CHITA_AHEAD = 6 * 60L
}
