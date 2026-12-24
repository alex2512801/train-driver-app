package ru.traindriver.routes.route

/** Подсчёт времени по строкам "ЧЧ:ММ". Дат у отдельных отметок нет, поэтому если конец
 *  "раньше" начала — это переход через полночь (поездка не бывает длиннее суток). */
object WorkTime {
    fun toMinutes(time: String): Int? {
        val parts = time.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val m = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        return h * 60 + m
    }

    /** null, если начало или конец не заполнены. */
    fun between(start: String, end: String): Int? {
        val from = toMinutes(start) ?: return null
        val to = toMinutes(end) ?: return null
        return (to - from + 24 * 60) % (24 * 60)
    }

    /** Простой, как в маршрутном листе, но сначала минуты: "42 мин / 0:42". */
    fun formatIdle(minutes: Int): String = "$minutes мин / ${format(minutes)}"

    fun format(minutes: Int): String = "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"
}
