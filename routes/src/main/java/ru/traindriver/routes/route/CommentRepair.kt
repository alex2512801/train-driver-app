package ru.traindriver.routes.route

/** Ставит на лист поездки столбец [COLUMN] — комментарий к остановке, который идёт в ленту под её временем.
 *  Пустая ячейка — лента как была. Работает после [StripRepair]: столбец стоит за его столбцами. */
object CommentRepair {
    const val COLUMN = "CW"
    private const val COLUMN_NUMBER = 101
    private const val WIDTH = "45"
    private val LINE = Regex("(<c\\b[^>]*\\br=\"CR(\\d+)\"[^>/]*>\\s*<f\\b[^>/]*>)(.*?)(</f>)", RegexOption.DOT_MATCHES_ALL)
    private val OCCUPIED = Regex("<c\\b[^>]*\\br=\"$COLUMN\\d+\"[^>/]*>")
    private val COLUMNS = Regex("<col\\b[^>]*/>")
    private val DIMENSION = Regex("(<dimension ref=\"A1:)C[R-V](\\d+\")")

    fun isNeeded(xml: String): Boolean =
        LINE.find(xml)?.let { it.groupValues[2] == "30" && "A30" in it.groupValues[3] && "${COLUMN}30" !in it.groupValues[3] } == true && !OCCUPIED.containsMatchIn(xml)

    fun repair(xml: String): String {
        if (!isNeeded(xml)) return xml
        val lines = LINE.replace(xml) { line ->
            val row = line.groupValues[2]
            "${line.groupValues[1]}${line.groupValues[3]}&amp;IF(OR(A$row=\"\",$COLUMN$row=\"\"),\"\",CHAR(13)&amp;CHAR(10)&amp;$COLUMN$row)${line.groupValues[4]}"
        }
        val cells = mutableMapOf<String, CellValue>(
            "${COLUMN}28" to CellValue.Styled(CellValue.Text("Комментарий"), "L29"),
            "${COLUMN}29" to CellValue.Styled(CellValue.Text("в ленту"), "L29")
        )
        for (row in RouteWorkbook.STOPS) cells["$COLUMN$row"] = CellValue.Styled(CellValue.Empty, "G$row")
        return widen(XlsxTemplate.fillSheet(lines, cells))
            .replace(DIMENSION) { "${it.groupValues[1]}$COLUMN${it.groupValues[2]}" }
            .replace("spans=\"1:${COLUMN_NUMBER - 1}\"", "spans=\"1:$COLUMN_NUMBER\"")
    }

    /** Столбец выделяется из промежутка, которым записана его ширина. */
    private fun widen(xml: String): String = COLUMNS.replace(xml) { column ->
        fun number(name: String) = XlsxTemplate.attribute(column.value, name).toIntOrNull() ?: 0
        val (min, max) = number("min") to number("max")
        if (COLUMN_NUMBER !in min..max) return@replace column.value
        fun part(from: Int, to: Int) = if (from > to) "" else column.value.replaceFirst("min=\"$min\"", "min=\"$from\"").replaceFirst("max=\"$max\"", "max=\"$to\"")
        val own = part(COLUMN_NUMBER, COLUMN_NUMBER).replace(Regex("\\s(?:width|customWidth|hidden)=\"[^\"]*\""), "").replaceFirst("<col", "<col width=\"$WIDTH\" customWidth=\"1\"")
        part(min, COLUMN_NUMBER - 1) + own + part(COLUMN_NUMBER + 1, max)
    }
}
