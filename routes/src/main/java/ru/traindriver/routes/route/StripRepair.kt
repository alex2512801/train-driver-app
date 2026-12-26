package ru.traindriver.routes.route

/** Ставит на лист поездки столбец [MARK_COLUMN] — отметку "да", с которой в ленту (AG1 и AG13) идёт время
 *  "Вне маршрута", а не время по маршруту. Что печатать, считают скрытые столбцы CT-CV; остальные формулы
 *  листа и "Итог" берут время по маршруту, как брали. */
object StripRepair {
    const val MARK_COLUMN = "CS"
    private const val ARRIVAL = "CT"
    private const val DEPARTURE = "CU"
    private const val IDLE = "CV"
    private const val HIDDEN_FROM = 98
    private const val HIDDEN_TO = 100
    /** Строки, из которых собирается лента. */
    private val ROWS = 30..99
    private val LINE = Regex("(<c\\b[^>]*\\br=\"CR(\\d+)\"[^>/]*>\\s*<f\\b[^>/]*>)(.*?)(</f>)", RegexOption.DOT_MATCHES_ALL)
    private val HEADER = Regex("<c\\b[^>]*\\br=\"AG1\"[^>/]*>.*?</c>", RegexOption.DOT_MATCHES_ALL)
    private val TIME = Regex("(?<![A-Z$])([BCD])(\\d+)\\b")
    private val OCCUPIED = Regex("<c\\b[^>]*\\br=\"(?:CS|CT|CU|CV)\\d+\"[^>/]*>")
    private val COLUMN = Regex("<col\\b[^>]*/>")
    private val DIMENSION = Regex("(<dimension ref=\"A1:)CR(\\d+\")")
    private const val YES_LIST = "sqref=\"K30:K67\""

    fun isNeeded(xml: String): Boolean =
        LINE.find(xml)?.let { it.groupValues[2] == "30" && TIME.containsMatchIn(it.groupValues[3]) } == true &&
            HEADER.find(xml)?.value?.contains("\$AY\$38") == true && !OCCUPIED.containsMatchIn(xml)

    fun repair(xml: String): String {
        if (!isNeeded(xml)) return xml
        val lines = LINE.replace(xml) { line ->
            line.groupValues[1] + TIME.replace(line.groupValues[3]) {
                (when (it.groupValues[1]) { "B" -> ARRIVAL; "C" -> DEPARTURE; else -> IDLE }) + it.groupValues[2]
            } + line.groupValues[4]
        }
        val header = HEADER.replace(lines) { it.value.replace("\$AY\$38", "\$$DEPARTURE\$28").replace("\$AY\$39", "\$$ARRIVAL\$28") }
        val stops = RouteWorkbook.STOPS
        val cells = mutableMapOf<String, CellValue>(
            "${MARK_COLUMN}28" to CellValue.Styled(CellValue.Text("Вне маршр."), "L29"),
            "${MARK_COLUMN}29" to CellValue.Styled(CellValue.Text("в ленту"), "L29"),
            "${DEPARTURE}28" to CellValue.Formula(range(DEPARTURE).let { "IFERROR(INDEX($it,MATCH(TRUE,INDEX($it<>\"\",0),0)),\"\")" }),
            "${ARRIVAL}28" to CellValue.Formula(range(ARRIVAL).let { "IFERROR(LOOKUP(2,1/($it<>\"\"),$it),\"\")" })
        )
        for (row in stops) cells["$MARK_COLUMN$row"] = CellValue.Styled(CellValue.Empty, "K$row")
        for (row in ROWS) {
            cells["$ARRIVAL$row"] = CellValue.Formula(printed(row, "L", "B"))
            cells["$DEPARTURE$row"] = CellValue.Formula(printed(row, "M", "C"))
            cells["$IDLE$row"] = CellValue.Formula("IF($MARK_COLUMN$row=\"да\",IF(OR($ARRIVAL$row=\"\",$DEPARTURE$row=\"\"),\"\",TEXT(MOD($DEPARTURE$row-$ARRIVAL$row,1),\"[ч]:мм\")&\" /\"),IF(D$row=\"\",\"\",D$row))")
        }
        return hideHelpers(XlsxTemplate.fillSheet(header, cells))
            .replace(YES_LIST, "sqref=\"K30:K67 $MARK_COLUMN${stops.first}:$MARK_COLUMN${stops.last}\"")
            .replace(DIMENSION) { "${it.groupValues[1]}$IDLE${it.groupValues[2]}" }
            .replace("spans=\"1:96\"", "spans=\"1:$HIDDEN_TO\"")
    }

    private fun range(column: String) = "$column${RouteWorkbook.STOPS.first}:$column${RouteWorkbook.STOPS.last}"

    private fun printed(row: Int, actual: String, route: String) =
        "IF(AND($MARK_COLUMN$row=\"да\",$actual$row<>\"\"),$actual$row,IF($route$row=\"\",\"\",$route$row))"

    /** Ширина столбцов записана промежутками: из того, где стоят расчётные столбцы, они выделяются. */
    private fun hideHelpers(xml: String): String = COLUMN.replace(xml) { column ->
        fun number(name: String) = XlsxTemplate.attribute(column.value, name).toIntOrNull() ?: 0
        val (min, max) = number("min") to number("max")
        if (min > HIDDEN_FROM || max < HIDDEN_TO || XlsxTemplate.attribute(column.value, "hidden") == "1") return@replace column.value
        fun part(from: Int, to: Int) = if (from > to) "" else column.value.replace(" hidden=\"0\"", "").replaceFirst("min=\"$min\"", "min=\"$from\"").replaceFirst("max=\"$max\"", "max=\"$to\"")
        part(min, HIDDEN_FROM - 1) + part(HIDDEN_FROM, HIDDEN_TO).replaceFirst("<col", "<col hidden=\"1\"") + part(HIDDEN_TO + 1, max)
    }
}
