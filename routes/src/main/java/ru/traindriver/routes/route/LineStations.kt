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
        "Укурей" to 6564, "Чернышевск" to 6587
    )
    private val KM_BY_NAME = (MAIN + SOUTH + EAST).associate { (name, km) -> normalize(name) to km }
    private val SOUTH_NAMES = SOUTH.map { normalize(it.first) }.toSet()
    private val EAST_NAMES = EAST.map { normalize(it.first) }.toSet()

    /** В списках станций приложения те же станции записаны немного иначе. */
    private fun normalize(name: String): String {
        val plain = name.trim().lowercase().removePrefix("вх.").trim().replace('ё', 'е')
            .replace("разъезд №", "раз-д ").replace(Regex("^чита-"), "чита ")
        return when (plain) {
            "петровский завод" -> "п-завод"
            "седловой" -> "седловая"
            else -> plain
        }
    }

    /** Километр станции или число, если вместо станции вписан сам километр. */
    fun kmOf(place: String): Int? = place.trim().toIntOrNull() ?: KM_BY_NAME[normalize(place)]

    fun branchOf(place: String): String? = when (normalize(place)) {
        in SOUTH_NAMES -> BRANCH_SOUTH
        in EAST_NAMES -> BRANCH_EAST
        else -> null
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
