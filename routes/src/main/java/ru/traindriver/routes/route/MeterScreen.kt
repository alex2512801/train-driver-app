package ru.traindriver.routes.route

/**
 * Показания счётчиков с фотографии дисплея электровоза: сверху расход, под ним рекуперация, строки
 * "N1: 10040484.8". Буквы распознаватель читает ненадёжно (он знает только латиницу), поэтому опора —
 * сами числа, номера N1-N4 и пустая строка заголовка между двумя группами. На других электровозах
 * показания стоят таблицей, см. [MeterTable].
 */
object MeterScreen {

    /** Распознанное слово: [x] и [right] — левый и правый края, [y] — середина по высоте. */
    data class Word(val text: String, val x: Float, val y: Float, val right: Float = x)

    /** Показания по порядку счётчиков без десятых; null — строка есть, но не прочиталась. */
    data class Readings(val traction: List<String?>, val regen: List<String?>, val locoNumber: String? = null, override val top: Float = 0f, override val bottom: Float = 0f) : PhotoArea {
        val isFull get() = (traction + regen).none { it == null }
    }

    private class Row(val value: String?, val label: Int?, val x: Float, val y: Float)

    private const val MAX_SECTIONS = 4
    /** Насколько строки могут стоять неровно, в долях промежутка между ними. */
    private const val UNEVEN = 0.3f
    /** Число распознаватель иногда рвёт: "105472 4.6". */
    private val NUMBER = Regex("(?<!\\d)(\\d(?: ?\\d){4,8}) ?[.,] ?\\d(?!\\d)")
    private val WITHOUT_POINT = Regex("(?<![\\d.,])\\d{6,10}(?![\\d.,])")
    private val LABEL = Regex("^[NMHИН№] ?([1-4])\\b")
    private val LOCO = Regex("\\d{3,5}")
    private val LOOKS_LIKE = mapOf('O' to '0', 'o' to '0', 'О' to '0', 'о' to '0', 'D' to '0', 'l' to '1', 'I' to '1', '|' to '1', 'S' to '5', 'B' to '8', 'В' to '8', 'Z' to '2', 'З' to '3')

    /** [lines] — слова построчно, как их отдал распознаватель. null — показаний на снимке не нашлось. */
    fun read(lines: List<List<Word>>): Readings? {
        val fixed = lines.filter { it.isNotEmpty() }.map { line -> line.map { it.copy(text = digits(it.text)) } }
        MeterTable.read(fixed)?.let { return it }
        val rows = fixed.mapNotNull { row(it, fixed) }.sortedBy { it.y }
        if (rows.size < 2) return null
        val step = rows.zipWithNext { a, b -> b.y - a.y }.min()
        if (step <= 0) return null
        val places = mutableListOf(0)
        for ((a, b) in rows.zipWithNext()) {
            val gap = (b.y - a.y) / step
            val whole = Math.round(gap)
            if (Math.abs(gap - whole) > UNEVEN * whole) return null
            places.add(places.last() + whole)
        }

        // Ищем, сколько секций и с какой строки начинается снимок, чтобы заголовок и номера сошлись.
        val fits = (1..MAX_SECTIONS).flatMap { sections -> (0 until sections).map { sections to it } }.filter { (sections, skipped) ->
            rows.indices.all { i ->
                val place = places[i] + skipped
                place != sections && place <= 2 * sections && (rows[i].label ?: number(place, sections)) == number(place, sections)
            }
        }
        val fewest = fits.minOfOrNull { it.first } ?: return null
        val (sections, skipped) = fits.filter { it.first == fewest }.singleOrNull() ?: return null
        if (rows.none { it.label != null } && rows.size < 2 * sections) return null
        val values = arrayOfNulls<String>(2 * sections + 1)
        rows.forEachIndexed { i, row -> values[places[i] + skipped] = row.value }
        val traction = values.take(sections)
        val regen = values.drop(sections + 1)
        // Видна одна группа — расход это или рекуперация, не понять.
        if (traction.all { it == null } || regen.all { it == null }) return null
        val loco = fixed.flatten().filter { LOCO.matches(it.text) && it.x > rows[0].x && Math.abs(it.y - rows[0].y) < step * 1.3f }.minByOrNull { Math.abs(it.y - rows[0].y) }
        return Readings(traction, regen, loco?.text, rows.first().y - step, rows.last().y + step)
    }

    private fun number(place: Int, sections: Int) = if (place < sections) place + 1 else place - sections

    private fun row(line: List<Word>, all: List<List<Word>>): Row? {
        val text = line.joinToString(" ") { it.text }
        val before = LABEL.find(text)
        val from = before?.let { it.range.last + 1 } ?: 0
        val found = NUMBER.find(text, from)
        val start = (found ?: WITHOUT_POINT.find(text, from) ?: return null).range.first
        var end = 0
        val word = line.first { end += it.text.length + 1; start < end }
        val height = 0.4f * lineStep(word, all)
        val label = before
            ?: all.filter { it !== line && it[0].x < word.x && Math.abs(it[0].y - word.y) < height }.firstNotNullOfOrNull { other -> LABEL.find(other.joinToString(" ") { it.text }) }
        // Точка не прочиталась — не ясно, где кончаются целые: такое число не берём.
        return Row(found?.groupValues?.get(1)?.replace(" ", ""), label?.groupValues?.get(1)?.toInt(), word.x, word.y)
    }

    /** Расстояние до ближайшего другого числа показаний. */
    private fun lineStep(word: Word, all: List<List<Word>>): Float =
        all.flatten().filter { it.text.count(Char::isDigit) >= 6 && it.y != word.y }.minOfOrNull { Math.abs(it.y - word.y) } ?: 0f

    /** "1OO40484.8" — буквы внутри числа, похожие на цифры. */
    internal fun digits(word: String): String {
        val label = Regex("^([NMHИН№])([lI|])([:;.]?)$").find(word)
        if (label != null) return label.groupValues[1] + "1" + label.groupValues[3]
        if (word.count(Char::isDigit) * 2 < word.length || word.first() in "NMHИН№") return word
        return word.map { LOOKS_LIKE[it] ?: it }.joinToString("")
    }
}
