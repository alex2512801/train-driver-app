package ru.traindriver.routes.route

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Железная дорога работает по московскому времени, поэтому даты маршрутов считаются по
 *  Москве, какой бы часовой пояс ни стоял в телефоне. */
object MoscowTime {
    val zone: TimeZone = TimeZone.getTimeZone("Europe/Moscow")

    fun format(pattern: String): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale("ru")).apply { timeZone = zone }

    fun shiftDays(millis: Long, days: Int): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = millis
            add(Calendar.DAY_OF_MONTH, days)
        }.timeInMillis
}
