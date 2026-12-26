package ru.traindriver.routes.route

/** Лист "Нормы эл. эн.": для каждой серии своя таблица. В первом столбце название серии, под ним участки,
 *  строка с номерами столбцов 1, 2, 3…, строка "РТ / Без РТ", дальше нагрузка на ось и нормы. Таблицы
 *  ищутся по названию серии, поэтому сдвинуть их на листе или назвать его иначе можно. */
object NormSheet {
    const val NAME = "Нормы эл. эн."

    class Wrong(message: String) : Exception(message)

    private class Block(val series: String, val columns: List<Int>, val column: Int, val names: Int, val labels: Int, val loads: Map<Int, Int>)

    /** Нормы из книги; серий, которых в ней нет, нет и в ответе. */
    fun read(workbook: XlsxTemplate): EnergyNormTable {
        val names = workbook.sheets.keys.filter { it.toIntOrNull() == null }.sortedBy { it != NAME } + workbook.sheets.keys.filter { it.toIntOrNull() != null }
        for (sheet in names) {
            val cells = at(workbook, sheet)
            val blocks = blocks(cells)
            if (blocks.isEmpty()) continue
            return EnergyNormTable.of(blocks.associate { block ->
                check(block, cells)
                block.series to block.loads.mapValues { (_, row) -> block.columns.map { number(cells[row to it]) } }
            })
        }
        throw Wrong("В файле не нашлась таблица норм. Нужен лист «$NAME» — такой, как в вашем маршрутном листе.")
    }

    /** Что вписать на лист [NAME], чтобы нормы на нём стали как в [table]; пусто — они уже такие. */
    fun changes(workbook: XlsxTemplate, table: EnergyNormTable): Map<String, CellValue> {
        if (NAME !in workbook.sheets) return emptyMap()
        val cells = at(workbook, NAME)
        val result = mutableMapOf<String, CellValue>()
        for (block in blocks(cells)) for ((load, row) in block.loads) block.columns.forEachIndexed { i, column ->
            val norm = table.coefficient(block.series, load, i / 2 + 1, withRegen = i % 2 == 0)
            if (!EnergyNormTable.sameNorm(norm, number(cells[row to column]))) result["${letters(column)}$row"] = norm?.let { CellValue.Number(it) } ?: CellValue.Empty
        }
        return result
    }

    private fun at(workbook: XlsxTemplate, sheet: String): Map<Pair<Int, Int>, CellValue> =
        workbook.read(listOf(sheet)).getValue(sheet).mapKeys { (cell, _) -> cell.dropWhile { it.isLetter() }.toInt() to cell.takeWhile { it.isLetter() }.fold(0) { sum, letter -> sum * 26 + (letter - 'A' + 1) } }

    private fun blocks(cells: Map<Pair<Int, Int>, CellValue>): List<Block> = cells.mapNotNull { (place, value) ->
        val series = (value as? CellValue.Text)?.let { text -> EnergyNormTable.SERIES.find { plain(it) == plain(text.value) } } ?: return@mapNotNull null
        val (top, column) = place
        val header = (top..top + HEADER_WITHIN).find { row -> (1..2).all { number(cells[row to column + it]) == it.toDouble() } } ?: return@mapNotNull null
        val loads = (header + 2..header + MAX_ROWS).takeWhile { load(cells[it to column]) != null }.associateBy { load(cells[it to column])!! }
        // Столбцы бывают пронумерованы с запасом: без подписи и без норм они не нужны.
        val columns = (1..EnergySection.NAMES.size * 2).takeWhile { number(cells[header to column + it]) == it.toDouble() }.map { column + it }
            .dropLastWhile { cells[header + 1 to it] == null && loads.values.all { row -> cells[row to it] == null } }
        if (loads.isEmpty()) null else Block(series, columns, column, header - 1, header + 1, loads)
    }.distinctBy { it.series }

    /** Участки и "РТ / Без РТ" должны стоять в том же порядке, иначе норма возьмётся не оттуда. */
    private fun check(block: Block, cells: Map<Pair<Int, Int>, CellValue>) {
        fun text(row: Int, column: Int) = (cells[row to column] as? CellValue.Text)?.value ?: ""
        block.columns.forEachIndexed { i, column ->
            val label = if (i % 2 == 0) "РТ" else "Без РТ"
            if (plain(text(block.labels, column)) != plain(label)) throw Wrong("Таблица ${block.series}: в столбце ${letters(column)} должно быть «$label», а там «${text(block.labels, column)}».")
            if (i % 2 != 0) return@forEachIndexed
            val expected = EnergySection.NAMES[i / 2]
            val found = text(block.names, column)
            if (found.isNotEmpty() && plain(found) != plain(expected)) throw Wrong("Таблица ${block.series}: в столбце ${letters(column)} должен быть участок «$expected», а там «$found».")
        }
        val wrong = block.loads.entries.firstNotNullOfOrNull { (load, row) ->
            block.columns.find { cells[row to it].let { cell -> cell != null && (number(cell) ?: -1.0) <= 0 } }?.let { "$load т на ось, ячейка ${letters(it)}$row" }
        }
        if (wrong != null) throw Wrong("Таблица ${block.series}: вместо нормы стоит не число — $wrong.")
    }

    private fun load(cell: CellValue?): Int? = number(cell)?.takeIf { it in 1.0..99.0 && it == Math.rint(it) }?.toInt()

    private fun number(cell: CellValue?): Double? = when (cell) {
        is CellValue.Number -> cell.value
        is CellValue.Text -> cell.value.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        else -> null
    }

    private fun plain(text: String) = text.filterNot { it.isWhitespace() }.lowercase().replace("карымская", "крм")

    private fun letters(column: Int): String = if (column == 0) "" else letters((column - 1) / 26) + ('A' + (column - 1) % 26)

    private const val HEADER_WITHIN = 6
    private const val MAX_ROWS = 60
}
