package ru.traindriver.routes.route

import android.content.Context
import org.json.JSONObject

/** Часы, которые машинист может вписать за месяц сам. [cell] — где они стоят на листе таблицы. */
enum class HourKind(val title: String, val cell: String? = null) {
    NORM("Графиковая норма"),
    /** Больничный, учёба и прочее: на столько меньше индивидуальная норма. */
    DISTRACTION("Отвлечения", "P4"),
    DAY_OFF("Выходные", "T4"),
    HOLIDAY("Праздничные", "S4"),
    DOUBLED("Сдвоенный поезд", "X4"),
    HEAVY("Тяжеловесный, длинносоставный"),
    OVER_250("Свыше 250 км"),
    OVER_350("Свыше 350 км"),
    RESERVE("Резервом")
}

/** Отработанное время за месяц: блок "Отработанное время" маршрутного листа. [routes] — поездки, у
 *  которых в этом месяце есть время; [manual] — вписанное вручную, оно важнее посчитанного. */
class MonthHours(val month: String, val routes: List<RouteEntry>, private val manual: Map<HourKind, Int> = emptyMap()) {
    private val parts = routes.associateWith { MonthSplit.part(it, month) }

    val work = parts.values.sumOf { it?.work ?: 0 }
    val passenger = parts.values.sumOf { it?.passenger ?: 0 }
    val night = parts.values.sumOf { it?.night ?: 0 }
    val total = work + passenger

    /** Второй столбец "тяж. и длин." таблицы. */
    val heavyWithPassenger = routes.filter { TripTime.isHeavyOrLong(it) }.sumOf { parts[it]?.total ?: 0 }

    private fun hours(filter: (RouteEntry) -> Boolean) = routes.filter(filter).sumOf { parts[it]?.work ?: 0 }

    /** Что получается из поездок; null — посчитать нельзя, только вписать. */
    fun counted(kind: HourKind): Int? = when (kind) {
        HourKind.NORM -> MonthNorm.minutes(month)
        HourKind.DISTRACTION, HourKind.DAY_OFF, HourKind.DOUBLED -> null
        HourKind.HOLIDAY -> routes.sumOf { MonthSplit.holidayMinutes(it, month) }
        HourKind.HEAVY -> hours { TripTime.isHeavyOrLong(it) }
        HourKind.OVER_250 -> hours { TripTime.shoulder(it) == TripTime.Shoulder.OVER_250 }
        HourKind.OVER_350 -> hours { TripTime.shoulder(it) == TripTime.Shoulder.OVER_350 }
        HourKind.RESERVE -> hours { TripTime.isReserve(it) }
    }

    fun value(kind: HourKind): Int = manual[kind] ?: counted(kind) ?: 0

    /** Графиковая норма; null — неизвестна. */
    val norm: Int? = manual[HourKind.NORM] ?: MonthNorm.minutes(month)

    /** Графиковая без отвлечений. */
    val individualNorm: Int? = norm?.let { (it - value(HourKind.DISTRACTION)).coerceAtLeast(0) }

    /** Больше нуля — осталось до нормы (недоработка), меньше — сверхурочные. */
    val left: Int? = individualNorm?.let { it - total }
}

/** Вписанное вручную, по месяцам. */
object MonthHoursStore {
    private fun prefs(context: Context) = context.getSharedPreferences("month_hours", Context.MODE_PRIVATE)

    fun load(context: Context, month: String): Map<HourKind, Int> {
        val json = JSONObject(prefs(context).getString(month, "{}")!!)
        return HourKind.values().filter { json.has(it.name) }.associateWith { json.getInt(it.name) }
    }

    fun save(context: Context, month: String, hours: Map<HourKind, Int>) {
        val json = JSONObject()
        for ((kind, minutes) in hours) json.put(kind.name, minutes)
        prefs(context).edit().apply { if (hours.isEmpty()) remove(month) else putString(month, json.toString()) }.apply()
    }

    /** Из таблицы Excel; то, что уже вписано в программе, не меняется. */
    fun addMissing(context: Context, month: String, hours: Map<HourKind, Int>) = save(context, month, hours + load(context, month))
}
