package ru.traindriver.routes.route

/** Исправляет расчёт нормы электроэнергии на листе поездки, на всех листах одинаково.
 *  1. Номер столбца в "Нормы эл. эн." формула ищет, считая от B, а берёт цифру, считая от A, и попадает
 *     на столбец левее: не "Чита1-Шилка с РТ", а "Шилка-Чита1 без РТ".
 *  2. Норму при изменении состава считают столбцы BK-BS, но списки, на которые они ссылаются (станции в
 *     AU:AV, нормы в DF:FD), на листах пустые, и поезд в норму не попадает. Те же данные есть на листах
 *     "Данные" и "Нормы эл. эн.".
 *  3. Участок по километрам (CC3) у части пар станций определяется неверно: Шилка - Карымская выходит как
 *     Шилка - Чита 1, Хилок - Могзон — как ПЗВ - Чита 1. Правильно — как в [EnergySection]. */
object NormRepair {
    private const val NORMS = "'Нормы эл. эн.'!"
    private val SHIFTED = Regex("(VLOOKUP\\([^,]+,${Regex.escape(NORMS)}[^,]+,MATCH\\(IF\\([^)]*\\),${Regex.escape(NORMS)}[^,]+,0\\)),FALSE\\)")
    private const val EMPTY_STATIONS = "\$AU\$1:\$AV\$55"
    private const val EMPTY_NORMS = "BX30"
    private val FORMULA_CELL = Regex("<c\\b[^>]*\\br=\"(BL30|BQ30)\"[^>]*>(.*?)</c>", RegexOption.DOT_MATCHES_ALL)

    /** Условия участков в CC3: какие были и какие должны быть. */
    private val SECTIONS = listOf(
        "BA4<6196,BA5<5934,E10=\"нечетное\"" to "BA4>5933,BA4<6196,BA5<5933,E10=\"нечетное\"",
        "BA4<5934,BA5<6196,BA5>5934," to "BA4<5933,BA5<6196,BA5>5933,",
        "BA4>5933,BA5<6055," to "BA4>5932,BA5<6055,",
        "BA4<6055,BA5>5933," to "BA4<6055,BA5>5932,",
        "BA5<5951,BA5>5933," to "BA5<5951,BA5>5932,",
        "BA4>5933,BA4<5951,BA5<6196," to "BA4>5932,BA4<5951,BA5<6196,",
        "BA5<6054,BA5>5933," to "BA5<5951,BA5>5932,",
        "BA4<5951,BA4>5933,BA5<6296," to "BA4<5951,BA4>5932,BA5<6296,",
        "BA4>6295,,BA5<6195," to "BA4>6295,BA4<6443,BA5>6184,BA5<6195,",
        "BA4>6194,BA5<6543," to "BA4>6194,BA5>6442,BA5<6543,",
        "BA4<6446,BA4>6295,BA5>6194,E10" to "BA4<6446,BA4>6295,BA5>6194,BA5<6295,E10",
        "BA4>6445,BA5<6294," to "BA4>6445,"
    ).map { (old, new) -> escape(old) to escape(new) }
    private val SECTION_CELL = Regex("<c\\b[^>]*\\br=\"CC3\"[^>]*>.*?</c>", RegexOption.DOT_MATCHES_ALL)

    fun isNeeded(xml: String): Boolean = SHIFTED.containsMatchIn(xml) || broken(xml).isNotEmpty() || SECTION_CELL.find(xml)?.value?.let { cell -> SECTIONS.any { it.first in cell } } == true

    fun repair(xml: String): String {
        val cells = broken(xml).flatMap { column -> RouteWorkbook.STOPS.map { row -> "$column$row" to CellValue.Formula(if (column == "BL") kilometre(row) else coefficient(row)) } }.toMap()
        val filled = if (cells.isEmpty()) xml else XlsxTemplate.fillSheet(xml, cells)
        val norms = SHIFTED.replace(filled) { "${it.groupValues[1]}+1,FALSE)" }
        val section = SECTION_CELL.find(norms) ?: return norms
        return norms.replaceRange(section.range, SECTIONS.fold(section.value) { cell, (old, new) -> cell.replace(old, new) })
    }

    private fun escape(condition: String) = condition.replace("<", "&lt;").replace(">", "&gt;")

    /** Столбцы, которые берут данные из пустых списков. */
    private fun broken(xml: String): List<String> = FORMULA_CELL.findAll(xml).mapNotNull { cell ->
        val column = cell.groupValues[1].take(2)
        column.takeIf { (if (it == "BL") EMPTY_STATIONS else EMPTY_NORMS) in cell.groupValues[2] }
    }.toList()

    private fun kilometre(row: Int) = "IFERROR(IF(A$row=\"\",\"\",IF(ISNUMBER(A$row),A$row,VLOOKUP(A$row,Данные!\$AL\$2:\$AM\$56,2,0))),\"\")"

    private fun coefficient(row: Int): String {
        val series = listOf("ВЛ85" to "\$A\$60:\$BK\$80", "ВЛ80р (1)" to "\$A\$87:\$CA\$107", "ВЛ80р (1,5)" to "\$A\$114:\$CA\$134", "2ЭС5К" to "\$A\$33:\$CA\$53", "3ЭС5К" to "\$A\$6:\$CA\$26")
        val column = "MATCH(IF(\$D\$25>0,\$CC\$3*2-1,\$CC\$3*2),$NORMS\$B\$4:\$CA\$4,0)+1"
        return "IF(OR(BO$row=\"\",BN$row=\"\"),\"\"," + series.joinToString("") { (name, range) -> "IF(BO$row=\"$name\",VLOOKUP(BN$row,$NORMS$range,$column,FALSE)," } + "\"\"" + ")".repeat(series.size + 1)
    }
}
