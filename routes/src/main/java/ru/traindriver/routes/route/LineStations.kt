package ru.traindriver.routes.route

/** Километры станций — лист "Данные" маршрутного листа: по ним там считаются длина участка,
 *  участок норм и отношение километра к станции. От Карымской линия расходится, и километры
 *  на двух ветках совпадают, поэтому у места после Карымской нужна ещё и ветка. */
object LineStations {
    const val BRANCH_SOUTH = "Юг"
    const val BRANCH_EAST = "Восток"

    const val KM_KHILOK = 5933
    const val KM_CHITA_1 = 6195
    const val KM_KARYMSKAYA = 6295
    const val KM_CHERNYSHEVSK = 6587

    private val MAIN = listOf(
        "П-Завод" to 5783, "Декабристы" to 5789, "Баляга" to 5803, "Тарбагатай" to 5817, "Новопавловка" to 5827,
        "Хохотуй" to 5835, "Бада" to 5882, "Жипхеген" to 5906, "Хилок" to KM_KHILOK, "Гыршелун" to 5951,
        "Хушенга" to 5971, "Харагун" to 5993, "Тайдут" to 6013, "Могзон" to 6054, "Гонгота" to 6075,
        "Сохондо" to 6096, "Тургутуй" to 6106, "Яблоновая" to 6119, "Лесная" to 6139, "Домна" to 6163,
        "Черновская" to 6173, "Кадала" to 6185, "Чита 1" to KM_CHITA_1, "Чита 2" to 6198, "Антипиха" to 6204,
        "Атамановка" to 6215, "Кручина" to 6231, "Новая" to 6240, "Маккавеево" to 6254, "Дарасун" to 6264,
        "Туринская" to 6274, "Карымская" to KM_KARYMSKAYA
    )
    /** После Оловянной в таблице станций нет, а участок норм "до Борзи" есть — их километры из данных о пути. */
    private val SOUTH = listOf(
        "Адриановка" to 6314, "Седловая" to 6330, "Бурятская" to 6347, "Могойтуй" to 6371, "Остречная" to 6385,
        "Ага" to 6394, "Раз-д 71" to 6406, "Булак" to 6418, "Степь" to 6423, "Раз-д 72" to 6430, "Оловянная" to 6442,
        "Ясногорск-Забайкальский" to 6455, "Ясная" to 6464, "Раз-д 75" to 6470, "Бырка" to 6479, "Мирная" to 6487,
        "Безречная" to 6496, "Раз-д 114" to 6502, "Хадабулак" to 6510, "Шахтерская" to 6518, "Шерловая" to 6525,
        "Зун-Торей" to 6536, "Борзя" to 6542
    )
    private val EAST = listOf(
        "Тарская" to 6306, "Урульга" to 6337, "Зубарево" to 6375, "Размахнино" to 6394, "Солнцевая" to 6407,
        "Казаново" to 6428, "Шилка" to 6445, "Холбон" to 6458, "Приисковая" to 6489, "Куэнга" to 6526,
        "Укурей" to 6564, "Чернышевск" to KM_CHERNYSHEVSK, "Алеур" to 6595
    )
    /** Для выбора: от Читы на восток, от Читы на запад, затем южная ветка — как в маршрутном листе. */
    val NAMES: List<String> = run {
        val fromChita = MAIN.indexOfFirst { it.second == KM_CHITA_1 }
        (MAIN.drop(fromChita) + EAST + MAIN.take(fromChita).reversed() + SOUTH).map { it.first }
    }

    /** Сначала станции, которые начинаются с набранного, потом те, где оно в середине. */
    fun search(query: String): List<String> {
        val wanted = normalize(query)
        val (starts, others) = NAMES.partition { normalize(it).startsWith(wanted) }
        return starts + others.filter { normalize(it).contains(wanted) }
    }

    /** Место набрано до конца: четыре цифры километра или станция, длиннее которой с таким началом нет. */
    fun isComplete(place: String): Boolean {
        if (FULL_KM.matches(place.trim())) return true
        val wanted = normalize(place)
        return NAMES.map(::normalize).filter { it.startsWith(wanted) } == listOf(wanted)
    }

    private val FULL_KM = Regex("\\d{4}")
    private val KM_TEXT = Regex("^(\\d{4})\\s*км", RegexOption.IGNORE_CASE)
    private val SECTION_WORD = Regex("^(перегон|пер\\.)\\s*", RegexOption.IGNORE_CASE)

    /** Стоит до таблиц: он нужен уже при их создании, в [normalize]. */
    private val ENTRY_SIGNAL = Regex("^вх[. ]\\s*", RegexOption.IGNORE_CASE)

    private val KM_BY_NAME = (MAIN + SOUTH + EAST).associate { (name, km) -> normalize(name) to km }
    private val SOUTH_NAMES = SOUTH.map { normalize(it.first) }.toSet()
    private val EAST_NAMES = EAST.map { normalize(it.first) }.toSet()

    /** В списках станций приложения те же станции записаны немного иначе. */
    private fun normalize(name: String): String {
        val plain = name.trim().lowercase().replace(ENTRY_SIGNAL, "").trim().replace('ё', 'е')
            .replace("разъезд №", "раз-д ").replace(Regex("^чита-"), "чита ")
        return when (plain) {
            "петровский завод" -> "п-завод"
            "седловой" -> "седловая"
            else -> plain
        }
    }

    fun isSame(one: String, other: String): Boolean = one.isNotBlank() && normalize(one) == normalize(other)

    /** Километр станции или число, если вместо станции вписан сам километр. */
    fun kmOf(place: String): Int? = number(place) ?: KM_BY_NAME[normalize(place)]

    /** Километр могли записать и словами: "6234 км", "6234км 5 пк". */
    private fun number(place: String): Int? = place.trim().let { it.toIntOrNull() ?: KM_TEXT.find(it)?.groupValues?.get(1)?.toInt() }

    fun isKm(place: String): Boolean = number(place) != null

    /** Как место показать: станция — как есть, километр — "6386 км". */
    fun label(place: String): String = if (place.trim().toIntOrNull() != null) "${place.trim()} км" else place

    /** Такие километры есть и на востоке, и на юге: без выбора ветки место не определить. */
    fun needsBranch(place: String): Boolean = number(place)?.let { it > KM_KARYMSKAYA } ?: false

    fun branchOf(place: String): String? = when (normalize(place)) {
        in SOUTH_NAMES -> BRANCH_SOUTH
        in EAST_NAMES -> BRANCH_EAST
        else -> null
    }

    fun isEntrySignal(place: String): Boolean = ENTRY_SIGNAL.containsMatchIn(place.trim())

    /** Перегон "Новая-Маккавеево" — две его станции; у самих станций дефис тоже бывает. */
    fun section(place: String): Pair<String, String>? {
        if (kmOf(place) != null) return null
        val text = place.trim().replace(SECTION_WORD, "").replace('–', '-').replace('—', '-')
        return text.indices.filter { text[it] == '-' }.map { text.take(it).trim() to text.drop(it + 1).trim() }
            .find { (one, other) -> one.toIntOrNull() == null && other.toIntOrNull() == null && kmOf(one) != null && kmOf(other) != null }
    }

    /** К какой станции относится стоянка — предыдущая по ходу: для километра и для стоянки у
     *  входного светофора или на перегоне. Для стоянки на самой станции null. */
    fun previousStation(place: String, even: Boolean, branch: String?): String? {
        number(place)?.let { return stationBehind(it, even, branch) }
        section(place)?.let { (one, other) -> return if ((kmOf(one)!! < kmOf(other)!!) == even) one else other }
        if (!isEntrySignal(place)) return null
        val km = kmOf(place) ?: return null
        return stationBehind(if (even) km - 1 else km, even, branchOf(place) ?: branch)
    }

    /** За какой станцией по ходу движения находится километр — столбец "отношение к станции". */
    fun stationBehind(km: Int, even: Boolean, branch: String?): String? {
        if (km < MAIN.first().second) return null
        val line = when {
            km <= KM_KARYMSKAYA -> MAIN
            branch == BRANCH_SOUTH -> MAIN + SOUTH
            branch == BRANCH_EAST -> MAIN + EAST
            else -> return null
        }
        return (if (even) line.lastOrNull { it.second <= km } else line.firstOrNull { it.second > km })?.first
    }
}
