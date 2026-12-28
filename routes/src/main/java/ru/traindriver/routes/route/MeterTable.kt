package ru.traindriver.routes.route

import ru.traindriver.routes.route.MeterScreen.Word

/**
 * Второй вид дисплея — таблица «Электросчетчик»: строки "№6 Б", "№6 А", в первом столбце общий расход,
 * во втором рекуперация, дальше напряжение, ток и мощность. Счётчиков от двух до четырёх, десятых у
 * показаний нет — этим они и отличаются от остальных столбцов.
 */
internal object MeterTable {
    private const val MAX_ROWS = 4
    private const val UNEVEN = 0.35f
    private val READING = Regex("\\d{5,9}")
    private val DIGITS = Regex("\\d+")
    private val LABEL = Regex("^(?:N[eе°ºo]?|№) ?\\d{1,2}$")

    fun read(lines: List<List<Word>>): MeterScreen.Readings? {
        val words = lines.flatMap { joined(it) }
        val numbers = words.filter { READING.matches(it.text) }.sortedBy { it.x }
        if (numbers.size < 2) return null
        // Столбцы выровнены по левому краю.
        val near = numbers.maxOf { it.right - it.x } * 0.5f
        val columns = mutableListOf(mutableListOf(numbers[0]))
        for (number in numbers.drop(1)) if (number.x - columns.last().last().x > near) columns.add(mutableListOf(number)) else columns.last().add(number)
        if (columns.size < 2) return null
        val (traction, regen) = columns
        val labels = words.filter { LABEL.matches(it.text) && it.x < traction[0].x }
        // Число начинается левее остальных — к нему прилипло что-то из соседней клетки.
        for (column in listOf(traction, regen)) {
            val edge = column.maxOf { it.x }
            val stuck = column.filter { edge - it.x > 1.5f * (it.right - it.x) / it.text.length }
            if (stuck.isNotEmpty() && labels.isEmpty()) return null
            column.removeAll(stuck)
        }

        val step = listOf(traction, regen, labels).flatMap { column -> column.map { it.y }.sorted().zipWithNext { a, b -> b - a } }.minOrNull() ?: return null
        if (step <= 0) return null
        val all = traction + regen + labels
        val first = all.minOf { it.y }
        fun place(word: Word): Int? {
            val exact = (word.y - first) / step
            return Math.round(exact).takeIf { Math.abs(exact - it) <= UNEVEN * maxOf(it, 1) }
        }
        val count = all.maxOf { (place(it) ?: return null) + 1 }
        if (count !in 2..MAX_ROWS) return null
        fun values(column: List<Word>): List<String?>? {
            val values = arrayOfNulls<String>(count)
            for (word in column) {
                val at = place(word) ?: return null
                if (values[at] != null) return null
                values[at] = word.text
            }
            return values.toList()
        }
        return MeterScreen.Readings(values(traction) ?: return null, values(regen) ?: return null, null, first - 2 * step, all.maxOf { it.y } + step)
    }

    /** Разорванное число склеивается: "36362 344" с узким промежутком — одно показание. Но букву секции
     *  распознаватель читает цифрой ("№6 Б" — "Ne6 5"), и к показанию она не относится. */
    private fun joined(line: List<Word>): List<Word> {
        val result = mutableListOf<Word>()
        val label = line.indexOfFirst { LABEL.matches(it.text) }
        line.forEachIndexed { i, word ->
            val last = result.lastOrNull()
            val width = last?.let { (it.right - it.x) / it.text.length } ?: 0f
            when {
                label >= 0 && i == label + 1 && word.text.length == 1 -> return@forEachIndexed
                last == null || !DIGITS.matches(last.text) || !DIGITS.matches(word.text) || word.x - last.right >= 1.5f * width -> result.add(word)
                // Номер строки не прочитался: первая цифра это или буква секции — не ясно, такое число не берём.
                label < 0 && last.text.length == 1 -> result[result.lastIndex] = last.copy(text = "")
                else -> result[result.lastIndex] = last.copy(text = last.text + word.text, right = word.right)
            }
        }
        return result
    }
}
