package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceNumberTest {

    @Test
    fun meterSaidInAnyWay() {
        for (said in listOf(
            "девять ноль два семь семь ноль два", "девять миллионов двадцать семь тысяч семьсот два", "девяносто двадцать семь семьсот два",
            "девять ноль двадцать семь семьсот два", "девяносто двадцать семь семь ноль два"
        )) assertEquals(said, "9027702", VoiceNumber.digits(said))
        assertEquals("9000005", VoiceNumber.digits("девять миллионов пять"))
        assertEquals("1000", VoiceNumber.digits("тысяча"))
        assertEquals("500002", VoiceNumber.digits("пять ноль два нуля ноль два"))
        assertEquals("7200", VoiceNumber.digits("семьдесят два ноль ноль"))
        assertEquals("228562", VoiceNumber.digits("двести двадцать восемь пятьсот шестьдесят два"))
        assertEquals("1015", VoiceNumber.digits("десять пятнадцать"))
        assertEquals("9,25", VoiceNumber.digits("девять запятая двадцать пять", decimal = true))
        assertEquals("", VoiceNumber.digits("погода"))
    }

    @Test
    fun timeOfDay() {
        fun time(said: String) = VoiceNumber.time(said)?.let { "${it.first}:${it.second}" }
        assertEquals("12:40", time("двенадцать сорок"))
        assertEquals("12:40", time("один два четыре ноль"))
        assertEquals("12:40", time("двенадцать часов сорок минут"))
        assertEquals("05:30", time("ноль пять тридцать"))
        assertEquals("05:07", time("пять ноль семь"))
        assertEquals("20:05", time("двадцать пять"))
        assertEquals("20:05", time("двадцать ноль пять"))
        assertEquals("23:59", time("двадцать три пятьдесят девять"))
        assertEquals("00:00", time("ноль ноль ноль ноль"))
        assertEquals("18:00", time("восемнадцать ноль ноль"))
        assertEquals("23:null", time("двадцать три"))
        assertEquals(null, time("двадцать семьдесят"))
        assertEquals(null, time("сорок"))
    }
}
