package ru.traindriver.routes.route

import java.text.Normalizer

/** Распознаватель знает только латиницу и русские буквы отдаёт похожими: "КОТОВ" — "KOTOB", "3ЭС5К" — "39C5K".
 *  Здесь по прочитанному подбирается русское слово. */
internal object LookAlike {
    /** Чем русская буква бывает прочитана; первое — обычно. */
    private val READ_AS = mapOf(
        'А' to "A 4", 'Б' to "B E 6 5 S G", 'В' to "B 8 E", 'Г' to "T F I L R", 'Д' to "A I D L", 'Е' to "E", 'Ё' to "E", 'Ж' to "X K *", 'З' to "3 B 8 S",
        'И' to "H N U M W", 'Й' to "H N U M W", 'К' to "K", 'Л' to "JI J N A I M L 1", 'М' to "M", 'Н' to "H", 'О' to "O 0 Q", 'П' to "II N H M I LI TI",
        'Р' to "P", 'С' to "C", 'Т' to "T", 'У' to "Y V", 'Ф' to "O P D 0", 'Х' to "X", 'Ц' to "U LI L", 'Ч' to "Y 4 U H", 'Ш' to "III W LU M LLI", 'Щ' to "III W LU M LLI",
        'Ъ' to "B", 'Ы' to "BI B H", 'Ь' to "B", 'Э' to "3 9 S", 'Ю' to "IO HO 10 K", 'Я' to "R A 9 Y"
    ).mapValues { it.value.split(" ") }
    private const val RARE = 0.15f
    /** Сколько можно не угадать в слове на одну букву. */
    private const val ALLOWED = 0.25f
    private const val CLEARLY = 0.5f
    private const val VOWELS = "AEOYИ"

    /** Без надстрочных знаков, которые распознаватель находит в пятнах экрана. */
    fun clean(read: String): String = Normalizer.normalize(read, Normalizer.Form.NFD).filter { it.code < 0x300 }.uppercase()

    /** Одно слово из [words], явно самое похожее на прочитанное; null — похожих нет или их несколько. */
    fun <T> best(read: String, words: Collection<T>, text: (T) -> String): T? {
        val found = words.map { it to distance(read, text(it)) }.filter { (word, cost) -> cost <= ALLOWED * text(word).length }.sortedBy { it.second }
        if (found.isEmpty() || found.size > 1 && found[1].second - found[0].second < CLEARLY) return null
        return found[0].first
    }

    fun distance(read: String, russian: String): Float {
        val a = clean(read)
        val b = russian.uppercase()
        val cost = Array(a.length + 1) { FloatArray(b.length + 1) { Float.MAX_VALUE / 2 } }
        cost[0][0] = 0f
        for (j in 0..b.length) for (i in 0..a.length) {
            val now = cost[i][j]
            if (i < a.length) cost[i + 1][j] = minOf(cost[i + 1][j], now + 1)
            if (j == b.length) continue
            cost[i][j + 1] = minOf(cost[i][j + 1], now + 1)
            if (i < a.length) cost[i + 1][j + 1] = minOf(cost[i + 1][j + 1], now + if (a[i] == b[j]) 0f else 1f)
            READ_AS[b[j]]?.forEachIndexed { n, shape ->
                if (a.startsWith(shape, i)) cost[i + shape.length][j + 1] = minOf(cost[i + shape.length][j + 1], now + if (n == 0) 0f else RARE)
            }
        }
        return cost[a.length][b.length]
    }

    /** Незнакомая фамилия — приблизительно: Г и Т, И и Н по прочитанному не различить, её поправит машинист. */
    fun guess(read: String): String {
        val a = clean(read)
        val result = StringBuilder()
        var i = 0
        while (i < a.length) {
            val next = a.getOrNull(i + 1)
            val long = LONG.firstOrNull { a.startsWith(it.first, i) }
            if (long != null) {
                result.append(long.second)
                i += long.first.length
                continue
            }
            result.append(when (val c = a[i]) {
                'E' -> if (i == 0 && next != null && next in VOWELS) 'Б' else 'Е'
                'Y' -> if (i == 0 && next != null && next in VOWELS) 'Ч' else 'У'
                'H' -> if ((i == 0 || result.last() !in "АЕОУИЫЮЯ") && (next == null || next !in VOWELS)) 'И' else 'Н'
                else -> SINGLE[c] ?: ""
            })
            i++
        }
        return result.toString()
    }

    private val LONG = listOf("III" to "Ш", "II" to "П", "JI" to "Л", "BI" to "Ы", "IO" to "Ю", "LU" to "Ш")
    private val SINGLE = mapOf(
        'A' to 'А', 'B' to 'В', 'C' to 'С', 'K' to 'К', 'M' to 'М', 'N' to 'И', 'O' to 'О', '0' to 'О', 'P' to 'Р', 'T' to 'Т', 'X' to 'Х', '4' to 'Ч', '3' to 'З',
        '6' to 'Б', '5' to 'Б', '8' to 'В', 'W' to 'Ш', 'U' to 'Ц', 'J' to 'Л', 'L' to 'Л', 'I' to 'Г', 'F' to 'Г', 'R' to 'Я', 'S' to 'Э', '9' to 'Э', 'D' to 'Д', '-' to '-'
    )
}
