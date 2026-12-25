package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Фразы здесь — как их на самом деле слышит распознаватель. */
class VoicePhraseTest {
    private val trip = 1_797_584_400_000 // 18 декабря 2026, 12:00 по Москве

    private fun parse(text: String) = VoicePhrase.parse(text, trip, trip)

    private fun check(text: String, date: String?, time: String?, station: String?) {
        val phrase = parse(text)
        assertEquals(text, date, phrase.dateMillis?.let { MoscowTime.format("dd.MM.yyyy").format(it) })
        assertEquals(text, time, phrase.time)
        assertEquals(text, station, phrase.station?.nearest?.first())
    }

    @Test
    fun wholePhrase() {
        check("восемнадцатая декабря шестнадцать тридцать семь крымская", "18.12.2026", "16:37", "Карымская")
        check("семнадцатая двенадцатого двадцать два пятьдесят пять хилок", "17.12.2026", "22:55", "Хилок")
        check("тринадцатого декабря двадцать два часа тридцать минут станция крымская", "13.12.2026", "22:30", "Карымская")
        check("двадцать третья августа ноль восемь сорок шесть дыра сун", "23.08.2026", "08:46", "Дарасун")
        check("первое ноября семнадцать ноль-ноль без речной", "01.11.2026", "17:00", "Безречная")
        check("двадцать шестое апреля ноль три ноль пять счета один", "26.04.2027", "03:05", "Чита 1")
        check("четырнадцатая сентября двадцать один двенадцать разъезд семьдесят один", "14.09.2026", "21:12", "Раз-д 71")
        check("в семнадцатое ноября семнадцать одиннадцать зубарева", "17.11.2026", "17:11", "Зубарево")
    }

    @Test
    fun anyOrderAndParts() {
        check("чита один восемнадцатое декабря шестнадцать двадцать", "18.12.2026", "16:20", "Чита 1")
        check("станция чита один шестнадцать двадцать", null, "16:20", "Чита 1")
        check("двадцать часов", null, "20:00", null)
        check("вчера ноль девять сорок", "17.12.2026", "09:40", null)
        check("десятое декабря", "10.12.2026", null, null)
        check("второго января две тысячи двадцать седьмого года ноль один тридцать", "02.01.2027", "01:30", null)
        check("тридцать первое декабря двадцать шестого года двадцать три пятьдесят", "31.12.2026", "23:50", null)
        check("тридцатое февраля", null, null, null)
        check("", null, null, null)
    }

    @Test
    fun doubtfulStationIsNotTakenSilently() {
        assertTrue(parse("десять двадцать хилок").station!!.sure)
        assertFalse(parse("десять двадцать кушинга").station!!.sure)
        val other = parse("десятое декабря шестнадцать двадцать хабаровск два").station!!
        assertFalse(other.sure)
        assertEquals("Хабаровск 2", other.heard)
    }

    @Test
    fun yearIsNearestToTheTrip() {
        val january = MoscowTime.withDate(trip, 2027, 0, 1)
        val date = VoicePhrase.parse("тридцать первое декабря", january, january).dateMillis!!
        assertEquals("31.12.2026", MoscowTime.format("dd.MM.yyyy").format(date))
        assertNull(parse("хилок").dateMillis)
    }
}
