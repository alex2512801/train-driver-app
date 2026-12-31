package ru.traindriver.routes.route

/** Разбор сказанного "восемнадцатое декабря шестнадцать тридцать семь Карымская": дата, время и
 *  станция в любом порядке. Чего не сказали, то null. */
class VoicePhrase private constructor(val dateMillis: Long?, val time: String?, val station: Station?) {

    /** [heard] — как услышано; [nearest] — станции из списка, самые похожие по звучанию.
     *  Большинства названий распознаватель не знает и слышит "крымская", "дыра сун". */
    class Station(val heard: String, val nearest: List<String>, val sure: Boolean)

    private class Item(val source: String, val number: Int?, val ordinal: Boolean = false) {
        var used = false
        val free get() = number != null && !used
    }

    companion object {
        private val UNITS = listOf("ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять", "десять", "одиннадцать",
            "двенадцать", "тринадцать", "четырнадцать", "пятнадцать", "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать")
        private val CARDINALS = UNITS.withIndex().associate { it.value to it.index } +
            mapOf("одна" to 1, "две" to 2, "двадцать" to 20, "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50, "шестьдесят" to 60,
                "семьдесят" to 70, "восемьдесят" to 80, "девяносто" to 90, "сто" to 100)
        private val ORDINALS = mapOf("перв" to 1, "втор" to 2, "трет" to 3, "четверт" to 4, "пят" to 5, "шест" to 6, "седьм" to 7, "восьм" to 8,
            "девят" to 9, "десят" to 10, "двадцат" to 20, "тридцат" to 30) + UNITS.drop(11).withIndex().associate { it.value.dropLast(1) to it.index + 11 }
        private val ORDINAL = Regex("(.+?)(ое|ого|ая|ый|ой|ом|ую|ье|ьего|ья|ий|ью)")
        private val MONTHS = listOf("январь", "февраль", "март", "апрель", "май", "июнь", "июль", "август", "сентябрь", "октябрь", "ноябрь", "декабрь")
        private val MONTH_FORMS = MONTHS.withIndex().flatMap { (i, name) ->
            listOf(name to i, (if (name.last() in "ьй") name.dropLast(1) + "я" else name + "а") to i)
        }.toMap()
        private val RELATIVE = mapOf("сегодня" to 0, "вчера" to -1, "позавчера" to -2)
        private val FILLER = Regex("в|во|на|и|дата|время|выдач\\S*|справк\\S*|станци\\S*|час|часа|часов|минут\\S*|год|года|тысяч\\S*")

        /** Слова, которыми называют дату и время. */
        val DATE_WORDS: List<String> = CARDINALS.keys.toList() + MONTH_FORMS.keys + RELATIVE.keys + ORDINALS.keys.filter { it != "трет" }.flatMap { stem ->
            val said = if (stem == "четверт") "четвёрт" else stem
            listOf("${said}ое", "${said}ого")
        } + listOf("третье", "третьего", "час", "часа", "часов", "минут", "минуты", "минута")

        private val HOUR = Regex("час|часа|часов")
        private const val SURE_DISTANCE = 0.25
        private const val SURE_MARGIN = 0.1
        private const val SIMILAR_DISTANCE = 0.45

        /** [tripMillis] — дата поездки: год не называют, берётся ближайший к ней. */
        fun parse(text: String, tripMillis: Long, nowMillis: Long): VoicePhrase {
            val items = items(text.lowercase().replace('ё', 'е').split(Regex("[^а-я]+")).filter { it.isNotEmpty() })
            val date = date(items, tripMillis, nowMillis)
            val time = time(items)
            val rest = items.filter { !it.used && !FILLER.matches(it.source) }
            val heard = rest.joinToString(" ") { it.number?.toString() ?: it.source }
            return VoicePhrase(date, time, if (rest.any { it.number == null }) station(heard) else null)
        }

        private fun items(words: List<String>): List<Item> {
            val result = mutableListOf<Item>()
            var i = 0
            fun cardinal(at: Int) = words.getOrNull(at)?.let { CARDINALS[it] }
            fun ordinal(at: Int) = words.getOrNull(at)?.let { ORDINAL.matchEntire(it) }?.let { ORDINALS[it.groupValues[1]] }
            while (i < words.size) {
                val value = cardinal(i)
                val next = cardinal(i + 1)
                val nextOrdinal = ordinal(i + 1)
                val item = when {
                    value == null -> Item(words[i], ordinal(i), ordinal(i) != null)
                    value == 0 && next != null && next in 0..9 -> Item("", next)
                    value == 100 && next != null && next < 100 -> {
                        val unit = cardinal(i + 2)?.takeIf { next >= 20 && it in 1..9 }
                        if (unit != null) i++
                        Item("", 100 + next + (unit ?: 0))
                    }
                    value in 20..90 && next != null && next in 1..9 -> Item("", value + next)
                    value in 20..90 && nextOrdinal != null && nextOrdinal in 1..9 -> Item("", value + nextOrdinal, ordinal = true)
                    else -> Item(words[i], value)
                }
                i += if (item.source.isEmpty()) 2 else 1
                result.add(item)
            }
            return result
        }

        private fun date(items: List<Item>, tripMillis: Long, nowMillis: Long): Long? {
            items.firstOrNull { it.source in RELATIVE }?.let {
                it.used = true
                return onDay(tripMillis, MoscowTime.shiftDays(nowMillis, RELATIVE.getValue(it.source)))
            }
            var day: Int? = null
            var month: Int? = null
            var end = 0
            for (i in 1 until items.size) {
                val first = items[i - 1].takeIf { it.number in 1..31 } ?: continue
                val second = items[i]
                month = MONTH_FORMS[second.source] ?: second.number?.takeIf { first.ordinal && second.ordinal && it in 1..12 }?.minus(1) ?: continue
                day = first.number
                first.used = true
                second.used = true
                end = i + 1
                break
            }
            if (day == null || month == null) return null
            val year = year(items, end)
            fun millis(y: Int) = MoscowTime.withDate(tripMillis, y, month, day).takeIf { MoscowTime.calendar(it)[java.util.Calendar.DAY_OF_MONTH] == day }
            if (year != null) return millis(year)
            val tripYear = MoscowTime.calendar(tripMillis)[java.util.Calendar.YEAR]
            return (tripYear - 1..tripYear + 1).mapNotNull { millis(it) }.minByOrNull { kotlin.math.abs(it - tripMillis) }
        }

        /** "двадцать шестого года", "две тысячи двадцать шестого" сразу после даты. */
        private fun year(items: List<Item>, from: Int): Int? {
            var i = from
            if (items.getOrNull(i)?.number == 2 && items.getOrNull(i + 1)?.source?.startsWith("тысяч") == true) {
                items[i].used = true
                i += 2
            } else if (items.getOrNull(i + 1)?.source?.startsWith("год") != true) return null
            val item = items.getOrNull(i)?.takeIf { it.number in 0..99 } ?: return null
            item.used = true
            return 2000 + item.number!!
        }

        private fun time(items: List<Item>): String? {
            for (i in items.indices) {
                val hour = items[i].takeIf { it.free && it.number!! <= 23 } ?: continue
                // "Чита один шестнадцать двадцать": единица — от названия станции.
                val afterName = items.getOrNull(i - 1)?.let { it.number == null && !it.used && !FILLER.matches(it.source) } == true
                if (afterName && items.getOrNull(i + 1)?.free == true && items.getOrNull(i + 2)?.free == true) continue
                val named = items.getOrNull(i + 1)?.source?.let { HOUR.matches(it) } == true
                val minute = items.getOrNull(if (named) i + 2 else i + 1)?.takeIf { it.free && it.number!! <= 59 }
                if (minute == null && !named) continue
                hour.used = true
                minute?.used = true
                return "%02d:%02d".format(hour.number, minute?.number ?: 0)
            }
            return null
        }

        private fun onDay(tripMillis: Long, dayMillis: Long): Long = MoscowTime.calendar(dayMillis).let {
            MoscowTime.withDate(tripMillis, it[java.util.Calendar.YEAR], it[java.util.Calendar.MONTH], it[java.util.Calendar.DAY_OF_MONTH])
        }

        /** Из [names] те, что звучат похоже на услышанное, самые похожие первыми. */
        fun similar(heard: String, names: Collection<String>): List<String> {
            val key = sound(heard)
            // Инициалы обычно не называют: сравнивается и вся запись, и одна фамилия.
            return names.associateWith { minOf(distance(key, sound(it)), distance(key, sound(it.trim().substringBefore(' ')))) }
                .filterValues { it <= SIMILAR_DISTANCE }.entries.sortedBy { it.value }.take(3).map { it.key }
        }

        /** Цифры в названии ("Чита 1") могут быть и словами. */
        internal fun station(said: String): Station {
            val heard = items(said.lowercase().replace('ё', 'е').split(' ').filter { it.isNotEmpty() }).joinToString(" ") { it.number?.toString() ?: it.source }

            val key = sound(heard)
            val ranked = LineStations.NAMES.map { it to distance(key, sound(spoken(it))) }.sortedBy { it.second }
            val sure = ranked[0].second < SURE_DISTANCE && ranked[1].second - ranked[0].second >= SURE_MARGIN
            return Station(heard.replaceFirstChar { it.uppercase() }, ranked.take(3).map { it.first }, sure)
        }

        private fun spoken(name: String) = when (name) {
            "П-Завод" -> "петровский завод"
            else -> name.replace("Раз-д", "разъезд")
        }

        /** Похожие на слух буквы — одинаковые: безударные гласные, глухие и звонкие. */
        private fun sound(text: String): String {
            val result = StringBuilder()
            for (c in text.lowercase()) {
                val same = when (c) {
                    'о', 'ё', 'я' -> 'а'
                    'е', 'э', 'ы', 'й' -> 'и'
                    'ю' -> 'у'
                    'б' -> 'п'
                    'д' -> 'т'
                    'г' -> 'к'
                    'в' -> 'ф'
                    'з', 'ц' -> 'с'
                    'ж', 'щ' -> 'ш'
                    else -> c
                }
                if (same.isLetterOrDigit() && same !in "ьъ" && (same.isDigit() || same != result.lastOrNull())) result.append(same)
            }
            return result.toString()
        }

        /** Доля букв, которые надо исправить, чтобы получить одно из другого. */
        private fun distance(a: String, b: String): Double {
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length].toDouble() / maxOf(a.length, b.length, 1)
        }
    }
}
