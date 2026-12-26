package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Фразы здесь — как их на самом деле слышит распознаватель. */
class VoiceTextTest {

    @Test
    fun signalsAndTracks() {
        for ((said, written) in listOf(
            "эм двести семьдесят три" to "М273", "эн эм бэ" to "НМБ", "че один" to "Ч1", "эн три а" to "Н3А", "эн ка" to "НК",
            "сто четырнадцатой путь" to "114 путь", "третий путь" to "3 путь", "двадцать второй путь" to "22 путь", "двенадцать путь" to "12 путь",
            "три э эс пять ка" to "3ЭС5К", "девятнадцать девяносто семь" to "1997"
        )) assertEquals(said, written, VoiceText.code(said))
    }

    @Test
    fun comments() {
        for ((said, written) in listOf(
            "стоянка под с крещение сорок минут" to "стоянка под скрещение 40 минут",
            "неисправность локомотива отправились в двенадцать сорок" to "неисправность локомотива отправились в 12:40",
            "пропуск пассажирского поезда номер сто" to "пропуск пассажирского поезда номер 100",
            "стоим на сто четырнадцатом пути" to "стоим на 114 пути", "первый раз" to "первый раз", "ещё один вагон" to "ещё один вагон",
            "поезд две тысячи сорок" to "поезд 2040", "вагон номер два семь семь" to "вагон номер 277"
        )) assertEquals(said, written, VoiceText.prose(said))
    }

    @Test
    fun places() {
        assertEquals("6195", VoiceText.place("шесть тысяч сто девяносто пять километр").km)
        assertEquals("6195", VoiceText.place("шестьдесят один девяносто пять").km)
        assertEquals("Карымская", VoiceText.place("станция крымская").station!!.nearest.first())
        assertEquals("Чита 1", VoiceText.place("чита один").station!!.nearest.first())
        val entry = VoiceText.place("входной новая")
        assertEquals("вх. Новая", entry.text(entry.station!!.nearest.first()))
        assertEquals(null, VoiceText.place("").station)
    }

    @Test
    fun rareNamesComeFromEarlierTrips() {
        val known = listOf("Батуев А.И.", "Петров", "Доржиев")
        assertEquals("Батуев А.И.", VoicePhrase.similar("бату ив", known).first())
        assertEquals("Доржиев", VoicePhrase.similar("да ржев", known).first())
        assertTrue(VoicePhrase.similar("сидоренко", known).isEmpty())
    }
}
