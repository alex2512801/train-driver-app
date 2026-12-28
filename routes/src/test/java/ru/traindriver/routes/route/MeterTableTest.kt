package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Таблица «Электросчетчик»: слова и места — как их отдал распознаватель на настоящем снимке. */
class MeterTableTest {
    private fun word(text: String, x: Int, y: Int) = MeterScreen.Word(text, x.toFloat(), y.toFloat(), x + text.length * 15.5f)

    private val header = listOf(
        listOf(word("100", 267, 225)), listOf(word("SneKTpoc4eTYMK", 260, 283)), listOf(word("O6unu", 371, 339), word("pacxon", 481, 341)),
        listOf(word("SHeprMa", 744, 345), word("Cuna", 1281, 354)), listOf(word("05:54:43", 1672, 164))
    )
    private val first = listOf(listOf(word("Ne6", 266, 380), word("5", 318, 380), word("36362344", 356, 383)), listOf(word("2789661", 732, 389)))
    private val second = listOf(listOf(word("Ne6", 267, 432), word("A", 318, 432), word("12522023", 359, 432)), listOf(word("1034193", 733, 437)))
    private val third = listOf(listOf(word("Ne6", 268, 484), word("B", 318, 484), word("9522024", 360, 484)), listOf(word("834195", 734, 488)))
    private val other = listOf(listOf(word("25939.7", 1055, 393)), listOf(word("2.7", 1265, 394)), listOf(word("13953.4", 1437, 398)))

    private fun check(traction: List<String?>, regen: List<String?>, lines: List<List<MeterScreen.Word>>) =
        assertEquals(listOf(traction, regen), MeterScreen.read(lines.shuffled(java.util.Random(3)))?.let { listOf(it.traction, it.regen) })

    @Test
    fun twoAndThreeMeters() {
        check(listOf("36362344", "12522023"), listOf("2789661", "1034193"), header + first + second + other)
        check(listOf("36362344", "12522023", "9522024"), listOf("2789661", "1034193", "834195"), header + first + second + third + other)
        // Точка у напряжения не прочиталась — это всё равно третий столбец.
        check(listOf("36362344", "12522023"), listOf("2789661", "1034193"), first + second + listOf(listOf(word("259397", 1055, 393))))
    }

    @Test
    fun unreadIsNotGuessed() {
        check(listOf("36362344", null), listOf("2789661", "1034193"), first + listOf(second[0].take(2), second[1]) + other)
        check(listOf("36362344", null, "9522024"), listOf("2789661", null, "834195"), first + listOf(second[0].take(2)) + third)
        assertNull(MeterScreen.read(listOf(first[0], second[0]) + other))
        assertNull(MeterScreen.read(first + other))
    }

    @Test
    fun brokenNumberIsJoined() {
        val torn = listOf(listOf(word("Ne6", 266, 380), word("5", 318, 380), word("36362", 356, 383), word("344", 440, 383)), first[1])
        check(listOf("36362344", "12522023"), listOf("2789661", "1034193"), torn + second)
        val tornStart = listOf(listOf(word("Ne6", 266, 380), word("5", 318, 380), word("3", 356, 383), word("6362344", 372, 383)), first[1])
        check(listOf("36362344", "12522023"), listOf("2789661", "1034193"), tornStart + second)
    }

    @Test
    fun sectionLetterIsNotADigitOfReading() {
        // "Б" прилипла к числу, "№6" не прочиталось или прочиталось отдельно.
        check(listOf(null, "12522023"), listOf("2789661", "1034193"), listOf(first[0].drop(1), first[1]) + second.map { line -> line.filter { it.text != "Ne6" } })
        val glued = listOf(listOf(word("Ne6", 266, 380)), listOf(word("536362344", 318, 383)), first[1])
        check(listOf(null, "12522023"), listOf("2789661", "1034193"), glued + second)
    }
}
