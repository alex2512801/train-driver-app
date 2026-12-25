package ru.traindriver.routes.route

/** Маршрутный лист прежнего образца (таблицы с 2016 года, без листов "Итог" и "Данные").
 *  Клетки ищутся по подписям, а не по адресам: сдвинутая строка или столбец чтению не мешают.
 *  Если какой-то подписи нет, лист не читается — иначе данные попали бы не в свои поля. */
internal class OldWorkbook(private val cells: Map<String, CellValue>) {

    private data class Place(val column: Int, val row: Int)

    private val byPlace = cells.entries.associate { (name, value) -> place(name) to value }
    private val labels = byPlace.entries.sortedWith(compareBy({ it.key.row }, { it.key.column }))
        .mapNotNull { (place, value) -> (value as? CellValue.Text)?.let { RouteWorkbookReader.letters(it.value) to place } }
        .filter { it.first.isNotEmpty() }.groupBy({ it.first }, { it.second })

    /** Подписи, которых на листе не нашлось. */
    val missing = mutableListOf<String>()
    private val result = mutableMapOf<String, CellValue>()
    private val notes = mutableListOf<String>()
    private var temperature: String? = null

    init {
        convert()
    }

    /** Ничего похожего на маршрутный лист. */
    val isOther: Boolean get() = missing.size > LABEL_COUNT / 2
    val isEmpty: Boolean get() = result.isEmpty() && notes.isEmpty()
    val date: CellValue? get() = result["B2"]

    fun entry(id: Long, date: Long): RouteEntry {
        // Счётчики в этих таблицах — в десятых долях.
        val e = RouteWorkbookReader.entry(result + ("E16" to CellValue.Text("нет")), id, date)
        return e.copy(temperatureC = e.temperatureC.ifBlank { temperature ?: "" }, notes = (e.notes.lines() + notes).filter { it.isNotBlank() }.joinToString("\n"))
    }

    private fun label(text: String, where: (Place) -> Boolean = { true }): Place? =
        labels[RouteWorkbookReader.letters(text)]?.find(where).also { if (it == null) missing.add(text) }

    private fun at(column: Int, row: Int): CellValue? = byPlace[Place(column, row)]

    private fun put(target: String, value: CellValue?) {
        if (value != null) result[target] = value
    }

    /** Время. "8:41(7:10)" — это 8:41, а остальное, как и нераспознанный текст, уходит в примечание. */
    private fun time(target: String, value: CellValue?, name: String, note: (String) -> Unit = { notes.add(it) }) {
        if (value !is CellValue.Text) return put(target, value)
        val clock = CLOCK.find(value.value)
        if (clock != null) put(target, CellValue.Text("${clock.groupValues[1]}:${clock.groupValues[2]}"))
        val rest = if (clock == null) value.value.trim() else value.value.drop(clock.value.length).trim()
        if (rest.isNotEmpty()) note("$name $rest")
    }

    private fun convert() {
        // Левый столбец: подпись, справа от неё одно или два значения.
        val direction = label("Направление")
        val left = direction?.column ?: 1
        fun row(text: String): Int? = label(text) { it.column == left }?.row
        row("№ маршрута")?.let { put("B1", at(left + 1, it)) }
        row("Дата")?.let { put("B2", at(left + 1, it)) }
        for ((text, target) in listOf(
            "Явка" to "B3", "Начало приемки" to "B4", "Сд. пред. бриг." to "B5", "Выход КП" to "B6", "Заход КП" to "B7", "Сдача лок-ва" to "B8", "Сдача" to "B9"
        )) row(text)?.let { time(target, at(left + 1, it), "$text:") }
        direction?.let { put("B10", kilometre(at(left + 1, it.row))); put("C10", kilometre(at(left + 2, it.row))) }
        row("Приб. безоп.")?.let { put("B11", at(left + 1, it)); put("C11", at(left + 2, it)) }
        row("№ кассеты")?.let { put("B12", at(left + 1, it)) }
        row("№ карты")?.let { put("C13", at(left + 2, it)) }
        row("п/м")?.let { put("B14", at(left + 1, it)) }
        for ((name, first) in listOf("тяга" to 16, "рекуп" to 21)) for (section in 1..4)
            row("\"$name\" $section сек")?.let { put("B${first + section - 1}", at(left + 1, it)); put("C${first + section - 1}", at(left + 2, it)) }

        val series = label("серия эл-за")
        series?.let { put("E1", at(it.column + 1, it.row)) }
        // Вес здесь один, и плотность поезда таблица считала по нему: это брутто.
        for ((text, target) in listOf(
            "№ эл-за" to "E2", "Приписка" to "E3", "№ поезда" to "E4", "Вес поезда" to "F5", "Кол-во осей" to "E6", "Усл. Длина" to "E7",
            "Сдал" to "F12", "Принял" to "F13", "t⁰=" to "F14"
        )) label(text) { it.column == series?.column }?.let { put(target, at(it.column + 1, it.row)) }

        passengers()
        traction()
        val stops = stops(left)
        label("Замечания")?.let { header ->
            for (row in header.row + 1 until (stops ?: header.row) - 1) text(at(header.column, row))?.let { remark ->
                val degrees = DEGREES.find(remark)
                if (degrees != null && temperature == null) temperature = degrees.groupValues[1].toInt().toString() else notes.add(remark)
            }
        }
        brakes()
        label("во II факт.")?.let { put("P17", at(it.column + 1, it.row)) }
    }

    private fun passengers() {
        val header = label("следование пассажиром") ?: return
        val column = header.column
        put("J2", at(column + 4, header.row))
        for ((text, row) in listOf("Явка" to 3, "Сдача" to 4, "№ поезда" to 5, "Отпр." to 6, "Приб." to 7, "направл." to 8)) {
            val found = label(text) { it.column == column && it.row > header.row } ?: continue
            fun value(shift: Int) = at(column + shift, found.row)
            when (row) {
                5 -> { put("H5", value(1)); put("J5", value(3)) }
                8 -> { put("H8", value(1)); put("I8", value(2)); put("J8", value(3)); put("L8", value(4)) }
                else -> { time("H$row", value(1), "пассажиром, $text"); time("J$row", value(3), "пассажиром, $text") }
            }
        }
    }

    private fun traction() {
        val from = label("От") ?: return
        val header = listOf("До", "Вид", "Серия", "№", "Серия", "№", "Серия", "№", "Серия", "№")
        if (header.withIndex().any { (i, name) -> (at(from.column + 1 + i, from.row) as? CellValue.Text)?.value?.trim() != name }) {
            missing.add("От, До, Вид, Серия, №")
            return
        }
        for (leg in 0..2) for ((i, target) in listOf("G", "H", "I", "J", "L", "M", "N", "O", "P", "Q", "R").withIndex())
            put("$target${12 + leg}", at(from.column + i, from.row + 1 + leg))
    }

    /** Возвращает строку с подписями столбцов. */
    private fun stops(left: Int): Int? {
        val header = label("станция или км") { it.column == left }
        val row = header?.row
        fun column(text: String, vararg rows: Int?): Int? = label(text) { it.column > left && it.row in rows }?.column
        val arrival = column("приб", row)
        val departure = column("отпр", row)
        val note = column("примечания", row, row?.minus(1))
        val changes = listOf("№ поезда" to "N", "нетто" to "O", "брутто" to "P", "осей" to "Q", "усл. дл." to "R").map { (text, target) -> column(text, row) to target }
        val end = label("общее время простоя") { it.column == left }?.row
        if (row == null || arrival == null || departure == null || note == null || end == null) return row
        for ((i, from) in (row + 1 until end).take(RouteWorkbook.STOPS.count()).withIndex()) {
            val to = RouteWorkbook.STOPS.first + i
            put("A$to", kilometre(at(left, from)))
            val words = mutableListOf<String>()
            text(at(note, from))?.let { words.add(it.replace("->", " → ").replace(MANEUVER, "ман. ").replace(Regex("\\s+"), " ").trim()) }
            time("B$to", at(arrival, from), "приб.") { words.add(it) }
            time("C$to", at(departure, from), "отпр.") { words.add(it) }
            // Перестановка с пути на путь без времени — манёвры, даже если "ман." не написано.
            val moved = words.size == 1 && "→" in words[0] && "B$to" !in result && "C$to" !in result
            if (words.isNotEmpty()) put("G$to", CellValue.Text((if (moved && !words[0].startsWith("ман.")) "ман. " else "") + words.joinToString(", ")))
            for ((column, target) in changes) if (column != null) put("$target$to", at(column, from))
        }
        return row
    }

    private fun brakes() {
        val force = label("нажатие на ось") ?: return
        val axles = label("кол-во осей") { it.row == force.row && it.column > force.column } ?: return
        var own = RouteWorkbook.OWN_BRAKES_FROM
        for (row in force.row + 1..force.row + 20) {
            val coefficient = at(force.column, row)
            if (coefficient is CellValue.Text && RouteWorkbookReader.letters(coefficient.value) == "всего") return
            val count = at(axles.column, row) ?: continue
            val known = BrakeShoeCategories.DEFAULT.indexOfFirst { it.coefficientValue() == (coefficient as? CellValue.Number)?.value }
            if (known >= 0) put("T${RouteWorkbook.BRAKES.first + known}", count)
            else if (own <= RouteWorkbook.BRAKES.last) {
                put("S$own", coefficient)
                put("T${own++}", count)
            }
        }
    }

    private fun text(value: CellValue?): String? = when (value) {
        is CellValue.Text -> value.value.trim().ifEmpty { null }
        is CellValue.Number -> RouteWorkbookReader.plain(value.value)
        else -> null
    }

    /** "6112 км" в программе — просто 6112. */
    private fun kilometre(value: CellValue?): CellValue? =
        (value as? CellValue.Text)?.let { KILOMETRE.find(it.value) }?.let { CellValue.Number(it.groupValues[1].toDouble()) } ?: value

    private companion object {
        /** Сколько подписей ищется на листе. */
        const val LABEL_COUNT = 50
        val CLOCK = Regex("^\\s*(\\d{1,2})[:.](\\d{2})(?!\\d)(:\\d{2})?")
        val DEGREES = Regex("^t\\s*=\\s*([+-]?\\d+)\\s*[°⁰]?\\s*[CСcс]?$")
        val KILOMETRE = Regex("^\\s*(\\d+)\\s*км\\.?\\s*$", RegexOption.IGNORE_CASE)
        val MANEUVER = Regex("^ман\\.?\\s*(раб\\.?)?\\s*", RegexOption.IGNORE_CASE)

        fun place(name: String): Place {
            val letters = name.takeWhile { it.isLetter() }
            return Place(letters.fold(0) { sum, c -> sum * 26 + (c - 'A' + 1) }, name.drop(letters.length).toInt())
        }
    }
}
