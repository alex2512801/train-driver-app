package ru.traindriver.routes.route

/** Число, сказанное вслух, — цифрами. Длинные числа (счётчики) диктуют по-разному: по одной цифре
 *  "девять ноль два", кусками "девяносто двадцать семь семьсот два" или целиком "девять миллионов
 *  двадцать семь тысяч семьсот два". */
object VoiceNumber {
    private val UNITS = listOf("ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять", "десять", "одиннадцать",
        "двенадцать", "тринадцать", "четырнадцать", "пятнадцать", "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать")
    private val TENS = listOf("двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят", "восемьдесят", "девяносто")
    private val HUNDREDS = listOf("сто", "двести", "триста", "четыреста", "пятьсот", "шестьсот", "семьсот", "восемьсот", "девятьсот")
    private val VALUES = UNITS.withIndex().associate { it.value to it.index } + TENS.withIndex().associate { it.value to it.index * 10 + 20 } +
        HUNDREDS.withIndex().associate { it.value to it.index * 100 + 100 } + mapOf("нуль" to 0, "одна" to 1, "одно" to 1, "две" to 2)
    private val MILLION = setOf("миллион", "миллиона", "миллионов")
    private val THOUSAND = setOf("тысяча", "тысячи", "тысяч")
    private val ZEROS = setOf("нуля", "ноля", "нулей", "нолей")
    private val COMMA = setOf("запятая", "точка", "целых", "целая")

    /** Все слова, которые здесь понимаются: распознаватель слушает только их. */
    val WORDS: List<String> = (VALUES.keys + MILLION + THOUSAND + ZEROS + COMMA).toList()

    private fun words(text: String) = text.lowercase().replace('ё', 'е').split(Regex("[^а-я]+")).filter { it.isNotEmpty() }

    fun isNumber(word: String) = word in VALUES || word in MILLION || word in THOUSAND || word in ZEROS

    /** Число внутри текста: отдельные числа остаются отдельными, "двенадцать сорок" — "12 40". */
    fun spaced(words: List<String>): String {
        if (words.any { it in MILLION || it in THOUSAND }) return whole(words)
        val parts = chunks(words)
        return if (parts.all { it.length == 1 }) parts.joinToString("") else parts.joinToString(" ")
    }

    /** Сказанные подряд числа по отдельности: "шесть тысяч двести двадцать один шестьдесят" — 6221 и 60. */
    fun separate(words: List<String>): List<String> {
        val result = mutableListOf<String>()
        var rest = words
        while (rest.isNotEmpty()) {
            val at = rest.indexOfFirst { it in THOUSAND }
            if (at < 0) return result + chunks(rest)
            // "Шестьдесят шесть тысяч" в поездке — это 60, а потом шесть тысяч: десятков тысяч здесь не бывает.
            val count = rest.take(at).lastOrNull()?.let { VALUES[it] }?.takeIf { it in 1..19 }
            result.addAll(chunks(rest.take(if (count == null) at else at - 1)))
            rest = rest.drop(at + 1)
            val next = chunks(rest.takeWhile { it !in THOUSAND })
            // "Две тысячи две тысячи": второе "две" — уже к следующим тысячам.
            val ownsNext = next.isNotEmpty() && next[0] != "0" && !(next.size == 1 && rest.any { it in THOUSAND })
            result.add("${(count ?: 1) * 1000 + if (ownsNext) next[0].toInt() else 0}")
            if (ownsNext) rest = rest.drop((1..rest.size).last { size -> rest.take(size).none { it in THOUSAND } && chunks(rest.take(size)).size == 1 })
        }
        return result
    }

    /** "" — числа не услышано. */
    fun digits(text: String, decimal: Boolean = false): String {
        val words = words(text)
        val comma = if (decimal) words.indexOfFirst { it in COMMA } else -1
        if (comma < 0) return whole(words)
        val tail = whole(words.drop(comma + 1))
        return whole(words.take(comma)).ifEmpty { "0" } + if (tail.isEmpty()) "" else ",$tail"
    }

    /** "двенадцать сорок" — 12 и 40; минуты null, если их ещё не сказали. */
    fun time(text: String): Pair<String, String?>? {
        val parts = chunks(words(text))
        if (parts.size == 4 && parts.all { it.length == 1 }) return clock(parts[0] + parts[1], parts[2] + parts[3])
        val joined = mutableListOf<String>()
        for (part in parts) if (joined.lastOrNull() == "0" && part.length == 1) joined[joined.lastIndex] = "0$part" else joined.add(part)
        return when (joined.size) {
            // Двадцати пяти часов не бывает: это 20:05.
            1 -> joined[0].toInt().let { if (it in 24..29) clock("20", "${it - 20}") else clock(joined[0], null) }
            2 -> clock(joined[0], joined[1])
            else -> null
        }
    }

    /** Время, набранное цифрами: "0820", "820", "8:20" — 08:20. */
    fun typedTime(typed: String): String? {
        val digits = typed.filter { it.isDigit() }
        if (digits.length !in 3..4) return null
        return clock(digits.dropLast(2), digits.takeLast(2))?.let { "${it.first}:${it.second}" }
    }

    val HOUR_WORDS = listOf("час", "часа", "часов", "минута", "минуты", "минут")

    /** "тридцать шесть часов двадцать минут" — 36 и 20; просто число — это часы. */
    fun duration(text: String): Pair<String, String>? {
        val words = words(text)
        val at = words.indexOfFirst { it.startsWith("час") }
        val onlyMinutes = at < 0 && words.any { it.startsWith("минут") }
        // "Час двадцать" — это 1:20.
        val hours = if (onlyMinutes) "0" else whole(if (at < 0) words else words.take(at)).ifEmpty { if (at >= 0) "1" else return null }
        val minutes = if (onlyMinutes) whole(words) else if (at < 0) "0" else whole(words.drop(at + 1)).ifEmpty { "0" }
        return if (hours.length > 3 || (minutes.toIntOrNull() ?: 60) > 59) null else hours to minutes.toInt().toString().padStart(2, '0')
    }

    private fun clock(hour: String, minute: String?): Pair<String, String?>? =
        if (hour.toInt() > 23 || (minute?.toInt() ?: 0) > 59) null else hour.padStart(2, '0') to minute?.padStart(2, '0')

    private fun whole(words: List<String>): String {
        if (words.none { it in MILLION || it in THOUSAND }) return chunks(words).joinToString("")
        var rest = words
        var result = ""
        for (scale in listOf(MILLION, THOUSAND)) {
            val at = rest.indexOfFirst { it in scale }
            if (at < 0) {
                if (result.isNotEmpty()) result += "000"
                continue
            }
            // Просто "тысяча" — это одна тысяча.
            val count = chunks(rest.take(at)).joinToString("").ifEmpty { "1" }
            result += if (result.isEmpty()) count else count.padStart(3, '0')
            rest = rest.drop(at + 1)
        }
        return result + chunks(rest).joinToString("").padStart(3, '0')
    }

    /** Слова складываются в число, пока каждое следующее младше: "семьсот" "два" — 702, а "два"
     *  "семь" — 2 и 7. */
    internal fun chunks(words: List<String>): List<String> {
        val result = mutableListOf<String>()
        var last = 0
        for (word in words) {
            if (word in ZEROS) {
                // "Два нуля" — это 00, а не 2 и 0.
                val count = result.lastOrNull()?.last()?.digitToInt()?.takeIf { it in 2..3 && last in 2..3 }
                if (count != null) {
                    val before = result.removeAt(result.lastIndex).toInt() - count
                    if (before > 0) result.add("$before")
                }
                repeat(count ?: 1) { result.add("0") }
                last = 0
                continue
            }
            val value = VALUES[word] ?: continue
            val fits = value > 0 && (last >= 100 && value < 100 || last in 20..90 && value < 10)
            if (fits) result[result.lastIndex] = "${result.last().toInt() + value}" else result.add("$value")
            last = value
        }
        return result
    }
}
