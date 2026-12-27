package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeterScreenTest {
    private fun line(y: Int, vararg words: String) = words.mapIndexed { i, text -> MeterScreen.Word(text, 170f + 160 * i, y.toFloat()) }

    private val clock = line(812, "12:56:54")
    private val title = line(900, "Pacxoд,", "KBTY", "33C5K")
    private val screen = listOf(
        line(975, "N1:", "10040484.8", "1505"), line(1060, "N2:", "9898182.4"), line(1138, "N3:", "9960703.4"),
        line(1215, "PeKynepauия,", "KBTY"), line(1290, "N1:", "1054724.6"), line(1368, "N2:", "969109.1"), line(1440, "N3:", "1031473.2")
    )
    private val traction = listOf("10040484", "9898182", "9960703")
    private val regen = listOf("1054724", "969109", "1031473")

    private fun check(expected: List<List<String?>>?, lines: List<List<MeterScreen.Word>>) =
        assertEquals(expected, MeterScreen.read(lines)?.let { listOf(it.traction, it.regen) })

    @Test
    fun wholeScreen() {
        val all = listOf(clock, title) + screen + listOf(line(1590, "6444", "6445", "6446"), line(1920, "6444", "KM", "10", "50"))
        check(listOf(traction, regen), all.shuffled(java.util.Random(1)))
        assertEquals("1505", MeterScreen.read(all)!!.locoNumber)
    }

    @Test
    fun lettersInsteadOfDigitsAndSplitWords() {
        val bad = screen.toMutableList()
        bad[0] = line(975, "Nl:", "1OO40484.8", "15O5")
        bad[1] = line(1060, "N2:", "9898182", ".4")
        bad[2] = line(1138, "N3", "9960703.4")
        bad[4] = line(1290, "N1:", "105472", "4.6")
        bad[5] = line(1368, "N2:", "969109", ".1")
        bad[6] = line(1440, "N3:", "1031473,", "2")
        check(listOf(traction, regen), bad)
        // Номера строк распознаватель отдал отдельно от чисел.
        check(listOf(traction, regen), screen.flatMap { l -> if (l[0].text.startsWith("N")) listOf(l.take(1), l.drop(1)) else listOf(l) })
    }

    @Test
    fun unreadLineIsNotGuessed() {
        check(listOf(listOf("10040484", null, "9960703"), regen), screen.filterIndexed { i, _ -> i != 1 })
        check(listOf(listOf(null, "9898182", "9960703"), regen), screen.drop(1))
        // Без точки непонятно, где кончаются целые.
        check(listOf(listOf("10040484", null, "9960703"), regen), screen.toMutableList().also { it[1] = line(1060, "N2:", "98981824") })
        check(listOf(listOf("10040484", null, null), listOf(null, "969109", "1031473")), listOf(screen[0], screen[5], screen[6]))
    }

    @Test
    fun otherSectionsAndNothing() {
        check(listOf(traction.take(2), regen.take(2)), listOf(screen[0], screen[1], line(1215, "N1:", "1054724.6"), line(1290, "N2:", "969109.1")))
        assertNull(MeterScreen.read(screen.take(3).map { it.drop(1) }))
        // Одна группа: расход или рекуперация — неизвестно.
        assertNull(MeterScreen.read(screen.take(3)))
        assertNull(MeterScreen.read(screen.takeLast(3)))
        assertNull(MeterScreen.read(listOf(clock, title)))
        assertNull(MeterScreen.read(emptyList()))
    }
}
