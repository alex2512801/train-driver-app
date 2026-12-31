package ru.traindriver.routes.route

/** Что диктуют в поле: от этого зависит, как записать услышанное. */
enum class VoiceKind { NUMBER, STATION, NAME, CODE, TEXT }

/** Сказанное вслух — в том виде, в каком это пишут в поле с буквами. */
object VoiceText {
    private val LETTERS = mapOf(
        "а" to "А", "бэ" to "Б", "бе" to "Б", "вэ" to "В", "ве" to "В", "гэ" to "Г", "ге" to "Г", "дэ" to "Д", "де" to "Д", "жэ" to "Ж",
        "зэ" to "З", "ка" to "К", "эль" to "Л", "эл" to "Л", "эм" to "М", "эн" to "Н", "о" to "О", "пэ" to "П", "пе" to "П", "эр" to "Р",
        "эс" to "С", "тэ" to "Т", "те" to "Т", "у" to "У", "эф" to "Ф", "ха" to "Х", "цэ" to "Ц", "че" to "Ч", "ша" to "Ш", "э" to "Э"
    )
    private val ORDINALS = mapOf(
        "перв" to "один", "втор" to "два", "трет" to "три", "четверт" to "четыре", "четвёрт" to "четыре", "пят" to "пять", "шест" to "шесть",
        "седьм" to "семь", "восьм" to "восемь", "девят" to "девять", "десят" to "десять", "одиннадцат" to "одиннадцать", "двенадцат" to "двенадцать",
        "тринадцат" to "тринадцать", "четырнадцат" to "четырнадцать", "пятнадцат" to "пятнадцать", "шестнадцат" to "шестнадцать",
        "семнадцат" to "семнадцать", "восемнадцат" to "восемнадцать", "девятнадцат" to "девятнадцать", "двадцат" to "двадцать",
        "тридцат" to "тридцать", "сороков" to "сорок", "пятидесят" to "пятьдесят", "шестидесят" to "шестьдесят", "семидесят" to "семьдесят",
        "восьмидесят" to "восемьдесят", "девяност" to "девяносто", "сот" to "сто", "двухсот" to "двести", "трехсот" to "триста",
        "четырехсот" to "четыреста", "пятисот" to "пятьсот", "шестисот" to "шестьсот", "семисот" to "семьсот", "восьмисот" to "восемьсот", "девятисот" to "девятьсот"
    )
    private val ORDINAL = Regex("(.+?)(ый|ой|ий|ая|ом|ого|ьего|ьем|ую)")
    private val TRACK = Regex("пут[ьи]|путем|путём")
    private val KM = Regex("километр\\S*")
    private val STATION = Regex("станци\\S*")
    private val ENTRY = Regex("(у )?входн\\S*( светофор\\S*| сигнал\\S*)?( станци\\S*)?")
    private val BEFORE_TIME = setOf("в", "во", "с", "со", "до", "к", "по")
    private val ONE = setOf("один", "одна", "одно")
    // Слова "скрещение" в словаре распознавателя нет.
    private val CROSSING = Regex("(?<![а-я])с (крещени\\S*)")

    /** Слова, из которых состоят номера сигналов, путей и серий: с ними буквы слышатся намного вернее. */
    val CODE_WORDS: List<String> = VoiceNumber.WORDS + LETTERS.keys + ORDINALS.keys.flatMap { stem -> listOf("ый", "ой").map { stem + it } } + listOf("третий", "путь", "пути")

    private fun split(said: String) = said.lowercase().split(Regex("[^а-яё]+")).filter { it.isNotEmpty() }

    internal fun cardinal(word: String): String? = ORDINAL.matchEntire(word)?.let { ORDINALS[it.groupValues[1]] }

    /** "эм двести семьдесят три" — М273, "сто четырнадцатый путь" — 114 путь. */
    fun code(said: String): String {
        val result = StringBuilder()
        val number = mutableListOf<String>()
        fun flush() {
            result.append(VoiceNumber.digits(number.joinToString(" ")))
            number.clear()
        }
        for (word in split(said)) {
            val letter = LETTERS[word]
            when {
                TRACK.matches(word) -> {
                    flush()
                    result.append(" путь ")
                }
                letter != null -> {
                    flush()
                    result.append(letter)
                }
                else -> number.add(cardinal(word) ?: word)
            }
        }
        flush()
        return result.toString().trim()
    }

    fun name(said: String): String = split(said).joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

    /** Обычный текст; числа — цифрами: "в двенадцать сорок" — "в 12:40", "сорок минут" — "40 минут". */
    fun prose(said: String): String {
        val words = split(CROSSING.replace(said.lowercase(), "с$1"))
        val result = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            var end = i
            while (end < words.size && VoiceNumber.isNumber(words[end])) end++
            // "На сто четырнадцатом пути" — номер пути, а в других местах "первый" остаётся словом.
            val track = words.getOrNull(end)?.let { cardinal(it) }?.takeIf { words.getOrNull(end + 1)?.let(TRACK::matches) == true }
            val number = words.subList(i, end) + listOfNotNull(track)
            when {
                number.isEmpty() -> {
                    result.add(words[i])
                    end = i + 1
                }
                track != null -> {
                    result.add(VoiceNumber.digits(number.joinToString(" ")))
                    end++
                }
                number.size == 1 && number[0] in ONE -> result.add(number[0])
                else -> {
                    val time = if (words.getOrNull(i - 1) in BEFORE_TIME) VoiceNumber.time(number.joinToString(" "))?.takeIf { it.second != null } else null
                    result.add(time?.let { "${it.first}:${it.second}" } ?: VoiceNumber.spaced(number))
                }
            }
            i = end
        }
        return result.joinToString(" ")
    }

    /** Место: километр цифрами или станция; [entry] — у входного светофора. Ничего не понято — оба null. */
    class Place(val km: String?, val station: VoicePhrase.Station?, val entry: Boolean) {
        fun text(name: String) = if (entry) "вх. $name" else name
    }

    fun place(said: String): Place {
        val lower = said.lowercase().trim()
        val entry = ENTRY.find(lower)?.takeIf { it.range.first == 0 }
        val words = split(if (entry != null) lower.removeRange(entry.range) else lower).filterNot { KM.matches(it) || STATION.matches(it) }
        return when {
            words.isEmpty() -> Place(null, null, false)
            words.all { VoiceNumber.isNumber(it) } -> Place(VoiceNumber.digits(words.joinToString(" ")), null, false)
            else -> Place(null, VoicePhrase.station(words.joinToString(" ")), entry != null)
        }
    }
}
