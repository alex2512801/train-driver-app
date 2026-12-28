package ru.traindriver.routes.route

import ru.traindriver.routes.route.MeterScreen.Word
import kotlin.math.abs

/**
 * Справка о поезде с фотографии экрана ГИД: номер, масса, длина, оси, электровоз и бригада. Опора — слова,
 * которые по-латински читаются так же ("Масса", "Осей", "Номер"), и сами числа. Экран снимают под углом,
 * поэтому наклон строк сверху и снизу разный: сначала строки выпрямляются.
 */
object TrainWindow {

    /** Чего не нашли или что не сошлось — null; [warnings] — что машинисту проверить глазами. */
    data class Train(
        val trainNumber: String? = null, val nettoT: String? = null, val bruttoT: String? = null, val axles: String? = null, val condLength: String? = null,
        val series: String? = null, val locoNumber: String? = null, val depotCode: String? = null, val crewCode: String? = null,
        /** Фамилия, как её прочитали: латинскими буквами. */
        val driver: String? = null,
        val warnings: List<String> = emptyList(),
        override val top: Float = 0f, override val bottom: Float = 0f, override val left: Float = 0f, override val right: Float = Float.MAX_VALUE
    ) : PhotoArea

    private val WEIGHT_TITLE = Regex("^M[AА]CC[AА].*")
    private val NUMBER_TITLE = Regex("^H[OО0]M.?P?.*")
    private val AXLES = Regex("(\\d{1,3}) ?\\(([^)]*)\\)?")
    private val AXLE_GROUP = Regex("(\\d{1,3}) ?[XХ×] ?(\\d{1,2})")
    private val WITH_LOCO = Regex("[=\\-] ?(\\d{2,3}) ?\\)")
    private val INDEX = Regex("\\b\\d{4} \\d{2,3} \\d{4}\\b")
    private val LOAD = Regex("(?<!\\d)(\\d{1,2})[.,] ?(\\d{2})(?!\\d)")
    private val TIME = Regex("\\d{1,2} ?: ?\\d{2}")
    private val RAILWAYS = setOf("80", "88", "92", "94", "96")
    /** Между строками "Масса" и "Осей" ещё четыре. */
    private const val WEIGHT_TO_AXLES = 5
    private const val MAX_SECTIONS = 4
    private const val TWO_2ES5K = "2х2ЭС5К"
    /** Четыре цифры номера и цифра секции. */
    private const val SECTION_DIGITS = 5
    private const val MAX_STUCK = 7
    private const val MAX_SLOPE = 0.15f

    fun read(lines: List<List<Word>>): Train? {
        val raw = lines.map { line -> line.map { it.copy(text = MeterScreen.digits(LookAlike.clean(it.text))) } }.filter { it.isNotEmpty() }
        val title = raw.flatten().filter { WEIGHT_TITLE.matches(it.text) }.minByOrNull { it.x } ?: return null
        val letter = (title.right - title.x) / title.text.length
        val words = straight(raw, title.x, letter).filter { it.x > title.x - 1.5f * letter }
        val weightY = words.first { it.text == title.text && it.x == title.x }.y

        val axleGroup = words.filter { AXLE_GROUP.containsMatchIn(it.text) && it.y > weightY }.minByOrNull { it.y } ?: return null
        val step = (axleGroup.y - weightY) / WEIGHT_TO_AXLES
        if (step <= 0) return null
        fun row(y: Float) = words.filter { abs(it.y - y) < 0.45f * step }.sortedBy { it.x }
        fun text(row: List<Word>) = row.joinToString(" ") { it.text }
        fun number(word: Word, length: IntRange) = word.text.length in length && word.text.all { it.isDigit() }
        val warnings = mutableListOf<String>()

        val axlesText = text(row(axleGroup.y))
        val axles = AXLES.find(axlesText)?.let { found ->
            val groups = AXLE_GROUP.findAll(found.groupValues[2]).toList()
            found.groupValues[1].takeIf { groups.sumOf { it.groupValues[1].toInt() * it.groupValues[2].toInt() } == it.toInt() }
        }
        val wagons = AXLE_GROUP.findAll(axlesText).sumOf { it.groupValues[1].toInt() }

        // Под словом "Масса" — брутто, ещё ниже нетто; у порожнего поезда там прочерк.
        val weights = words.filter { number(it, 1..5) && abs(it.x - title.x) < title.right - title.x && it.y > weightY + 0.5f * step && it.y < weightY + 2.6f * step }.sortedBy { it.y }
        var brutto = weights.firstOrNull { it.text.length >= 3 && it.y < weightY + 1.5f * step }
        val load = LOAD.find(axlesText.substringAfter(')'))?.let { "${it.groupValues[1]}.${it.groupValues[2]}".toDouble() }
        if (brutto != null && axles != null && load != null && abs(brutto.text.toInt() - load * axles.toInt()) > 0.006 * axles.toInt() + 1) {
            warnings.add("Вес прочитался как ${brutto.text}, но с нагрузкой на ось не сходится — впишите сами.")
            brutto = null
        }
        val empty = (2..4).any { n -> row(weightY + n * step).let { line -> line.size >= 2 && line[0].text.matches(Regex("\\D{1,2}[OО0]P")) && line[1].text == "$wagons" } }
        val netto = weights.firstOrNull { it.y > weightY + 1.5f * step }?.text ?: "0".takeIf { empty }

        var length = weights.firstOrNull()?.let { weight ->
            words.filter { number(it, 1..3) && it.x > weight.right && it.x < title.x + 2.3f * (title.right - title.x) && it.y > weightY + 0.5f * step && it.y < weightY + 2.4f * step }.minByOrNull { it.x }?.text
        }
        val withLoco = words.filter { abs(it.y - weightY) < 0.6f * step }.firstNotNullOfOrNull { WITH_LOCO.find(it.text) }?.groupValues?.get(1)?.toInt()
        if (length != null && withLoco != null && withLoco - length.toInt() !in 1..12) {
            warnings.add("Условная длина прочиталась как $length, но с длиной с локомотивом ($withLoco) не сходится — впишите сами.")
            length = null
        }

        // Номер поезда стоит в одной строке с индексом.
        val head = words.filter { it.y < weightY - 3 * step && NUMBER_TITLE.matches(it.text) }.minByOrNull { it.x }
        val first = words.filter { number(it, 3..5) && it.y < weightY - 3 * step }
        val trainNumber = first.filter { word -> INDEX.containsMatchIn(text(row(word.y).filter { it.x > word.right })) }.minByOrNull { it.x }
            ?: head?.let { title2 -> first.filter { it.y > title2.y && it.y < title2.y + 2.5f * step && it.x < title2.right }.minByOrNull { it.y } }

        // Таблица электровозов: каждая секция своей строкой, последняя цифра номера — секция.
        val table = (0 until MAX_SECTIONS).map { row(axleGroup.y + (2 + it) * step) }
        val crew = table[0]
        val numberTitle = row(axleGroup.y + step).firstOrNull { NUMBER_TITLE.matches(it.text) }
        fun section(row: List<Word>) = row.firstOrNull { word -> number(word, 3..MAX_STUCK) && if (numberTitle != null) abs(word.x - numberTitle.x) < numberTitle.right - numberTitle.x else word === row.getOrNull(1) }
        val sections = table.map { section(it) }.takeWhile { it != null }.filterNotNull()
        // К номеру прилипла цифра соседнего столбца — такая строка только считается.
        val named = crew.firstOrNull()?.takeIf { sections.isNotEmpty() && it !== sections[0] }?.let { series(it.text, sections.size) }
        val numbers = sections.filter { it.text.length <= SECTION_DIGITS }.map { it.text.dropLast(1).trimStart('0') }.distinct()
        // Два номера через черту — у ВЛ80, собранного из секций разных электровозов, и у двух 2ЭС5К; у остальных номер один.
        val agree = numbers.size == 1 || numbers.size == 2 && (named == null || named.startsWith("ВЛ80") || named == TWO_2ES5K)
        val locoNumber = numbers.takeIf { agree && it.none(String::isEmpty) }?.joinToString("/")
        if (sections.size == 1) warnings.add("Секция электровоза прочиталась одна — сверьте серию и номер.")
        if (numbers.size > 1 && !agree) warnings.add("Номера секций не сошлись (${numbers.joinToString()}) — впишите номер сами.")
        val series = named?.takeIf { it != TWO_2ES5K || numbers.size == 2 }

        val right = sections.firstOrNull()?.let { loco -> crew.filter { it.x > loco.right } } ?: emptyList()
        val service = right.indexOfFirst { '/' in it.text }
        val clock = right.indexOfFirst { ':' in it.text }
        val codes = right.withIndex().filter { (_, word) -> number(word, 4..4) && word.text.take(2) in RAILWAYS }
        val depot = codes.firstOrNull { if (service >= 0) it.index < service else clock < 0 || codes.size > 1 }?.value?.text
        val crewDepot = if (clock < 0) null else codes.lastOrNull { it.index < clock && if (service >= 0) it.index > service else codes.size > 1 }?.value?.text
        // Фамилия — всё после явки и отработанного времени.
        val times = TIME.findAll(text(right)).toList()
        val driver = if (times.size < 2) null else text(right).substring(times[1].range.last + 1).trim(' ', '.', ',').takeIf { name -> name.count { it.isLetter() } >= 3 }

        val found = Train(trainNumber?.text, netto, brutto?.text, axles, length, series, locoNumber, depot, crewDepot, driver, warnings)
        if (listOfNotNull(found.trainNumber, found.bruttoT, found.axles, found.locoNumber).size < 2) return null
        val own = words.filter { it.y > weightY - 6 * step && it.y < axleGroup.y + 4 * step }
        return found.copy(
            top = title.y - 6 * step, bottom = title.y + (WEIGHT_TO_AXLES + MAX_SECTIONS + 1) * step + 0.03f * (own.maxOf { it.right } - title.x),
            left = title.x - 2 * letter, right = (crew.maxOfOrNull { it.right } ?: own.maxOf { it.right }) + 3 * letter
        )
    }

    /** Серия по числу секций: у ВЛ80 в списке свои названия для двух, трёх и четырёх секций. */
    private fun series(read: String, sections: Int): String? {
        val name = LookAlike.best(read, LocomotiveTable.SERIES.map { it.substringBefore(" (") }.distinct()) { it }
        // У 2ЭС5К, 3ЭС5К и 4ЭС5К прочитанная цифра должна сойтись с числом секций.
        if (name != null && name.endsWith("ЭС5К") && name[0].isDigit()) return when {
            name[0].digitToInt() == sections -> name
            name == "2ЭС5К" && sections == 4 -> TWO_2ES5K
            else -> null
        }
        return LocomotiveTable.SERIES.filter { it.substringBefore(" (") == name }.let { same ->
            same.singleOrNull() ?: same.find { it.endsWith(when (sections) { 2 -> "(1)"; 3 -> "(1,5)"; 4 -> "(2)"; else -> "?" }) }
        }
    }

    /** Все слова на своих строках, как если бы экран сняли прямо: [Word.y] — высота строки у левого края [left]. */
    private fun straight(lines: List<List<Word>>, left: Float, letter: Float): List<Word> {
        fun center(word: Word) = (word.x + word.right) / 2
        class Slope(val y: Float, val slope: Float, val weight: Float)
        val slopes = lines.filter { line -> line.size >= 2 && line[0].x > left - 2 * letter && center(line.last()) - center(line[0]) > 12 * letter }.map { line ->
            val slope = (line.last().y - line[0].y) / (center(line.last()) - center(line[0]))
            Slope(line[0].y - slope * (center(line[0]) - left), slope, center(line.last()) - center(line[0]))
        }.filter { abs(it.slope) < MAX_SLOPE }
        if (slopes.isEmpty()) return lines.flatten()
        val total = slopes.sumOf { it.weight.toDouble() }.toFloat()
        val y0 = slopes.sumOf { (it.y * it.weight).toDouble() }.toFloat() / total
        val s0 = slopes.sumOf { (it.slope * it.weight).toDouble() }.toFloat() / total
        val spread = slopes.sumOf { ((it.y - y0) * (it.y - y0) * it.weight).toDouble() }.toFloat()
        val change = if (slopes.size < 3 || spread == 0f) 0f else slopes.sumOf { ((it.y - y0) * (it.slope - s0) * it.weight).toDouble() }.toFloat() / spread
        return lines.flatten().map { word ->
            val dx = center(word) - left
            word.copy(y = (word.y - (s0 - change * y0) * dx) / (1 + change * dx))
        }
    }
}
