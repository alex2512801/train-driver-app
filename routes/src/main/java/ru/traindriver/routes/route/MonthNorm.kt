package ru.traindriver.routes.route

import org.json.JSONException
import org.json.JSONObject
import java.util.GregorianCalendar

/** Графиковая норма часов по месяцам: производственный календарь, 40-часовая неделя. */
object MonthNorm {
    /** Переносы выходных: постановления Правительства РФ от 24.09.2025 № 1466 и от 17.09.2026 № 1187. */
    private val BUILT_IN = mapOf(
        2026 to listOf(120, 152, 168, 175, 151, 167, 184, 168, 176, 176, 159, 176),
        2027 to listOf(120, 151, 176, 175, 152, 167, 176, 176, 176, 168, 159, 176)
    )

    /** Загруженное из интернета, см. NormLoader; важнее встроенного — переносы иногда меняют. */
    @Volatile
    var loaded: Map<Int, List<Int>> = emptyMap()

    /** [month] — "2026-09"; null — нормы на этот год пока нет. */
    fun minutes(month: String): Int? {
        val year = month.take(4).toInt()
        return (loaded[year] ?: BUILT_IN[year])?.get(month.takeLast(2).toInt() - 1)?.times(60)
    }

    /** Календарь с xmlcalendar.ru: в месяце перечислены нерабочие дни, "*" — рабочий, но на час
     *  короче, "+" — выходной по переносу. null — это не календарь на [year]. */
    fun parse(json: String, year: Int): List<Int>? = try {
        val root = JSONObject(json)
        val months = root.getJSONArray("months")
        val hours = (0 until months.length()).map { months.getJSONObject(it) }.sortedBy { it.getInt("month") }.map { month ->
            val days = month.getString("days").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val short = days.count { it.endsWith("*") }
            val length = GregorianCalendar(year, month.getInt("month") - 1, 1).getActualMaximum(GregorianCalendar.DAY_OF_MONTH)
            (length - (days.size - short)) * 8 - short
        }
        hours.takeIf { root.getInt("year") == year && it.size == 12 && it.all { h -> h in POSSIBLE } }
    } catch (e: JSONException) {
        null
    }

    private val POSSIBLE = 80..200
}
