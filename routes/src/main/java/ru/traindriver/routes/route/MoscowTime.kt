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

    /** Московские часы и дата как миллисекунды без часового пояса. */
    fun wallClock(millis: Long): Long = millis + zone.getOffset(millis)

    fun calendar(millis: Long): Calendar = Calendar.getInstance(zone).apply { timeInMillis = millis }

    /** Другой день при том же времени суток; [month] с нуля, как в календаре Android. */
    fun withDate(millis: Long, year: Int, month: Int, day: Int): Long =
        calendar(millis).apply { set(year, month, day) }.timeInMillis

    fun shiftDays(millis: Long, days: Int): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = millis
            add(Calendar.DAY_OF_MONTH, days)
        }.timeInMillis
}
