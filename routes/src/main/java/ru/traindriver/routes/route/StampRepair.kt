package ru.traindriver.routes.route

/** Штамп (AG1) берёт справку и расчёт тормозных башмаков только первого поезда. Если передали другую справку,
 *  её номер поезда и нажатие пишутся в [TRAIN] и [FORCE], а расчёты после изменений состава — в [BRAKE_CALC];
 *  пустые ячейки — всё как было. Столбцы скрытые, см. [StripRepair]. */
object StampRepair {
    const val TRAIN = "CT1"
    const val FORCE = "CU1"
    const val BRAKE_CALC = "CV1"
    /** "нет" — расчёт на горный участок в штамп не идёт; пусто — идёт, как было в таблице всегда. */
    const val MOUNTAIN = "CW2"
    const val MOUNTAIN_TITLE = "CW1"
    private val OLD_MOUNTAIN = Regex("((?:\"|&quot;); (?:\"|&quot;)&amp;)\\\$U\\\$12")
    private val OLD_TRAIN = Regex("\\\$E\\\$4(&amp;(?:\"|&quot;) тормозами)")
    private val OLD_FORCE = Regex("\\\$U\\\$31(&amp;(?:\"|&quot;) передал)")
    private val OLD_CALC = Regex("\\\$U\\\$12(&amp;(?:\"\"|&quot;&quot;)&amp;CHAR\\(13\\)&amp;CHAR\\(10\\)&amp;(?:\"|&quot;)П/торм)")
    private val STAMP = Regex("<c\\b[^>]*\\br=\"AG1\"[^>/]*>.*?</c>", RegexOption.DOT_MATCHES_ALL)
    private val ROW = Regex("<row\\b[^>]*>")
    private val HEIGHT = Regex("\\sht=\"([^\"]*)\"")
    /** Штамп — объединённые строки 1-12. */
    private const val STAMP_ROWS = 12
    private const val LINE_HEIGHT = 15.0

    fun repair(xml: String): String {
        val stamp = STAMP.find(xml) ?: return xml
        fun free(cell: String) = !Regex("<c\\b[^>]*\\br=\"$cell\"[^>/]*>").containsMatchIn(xml)
        var fixed = stamp.value
        if (OLD_TRAIN.containsMatchIn(fixed) && OLD_FORCE.containsMatchIn(fixed) && free(TRAIN) && free(FORCE)) fixed = fixed
            .replace(OLD_TRAIN) { "IF(\$CT\$1=\"\",\$E\$4,\$CT\$1)${it.groupValues[1]}" }
            .replace(OLD_FORCE) { "IF(\$CU\$1=\"\",\$U\$31,\$CU\$1)${it.groupValues[1]}" }
        if (free(BRAKE_CALC)) fixed = fixed.replace(OLD_CALC) { "\$U\$12&amp;IF(\$CV\$1=\"\",\"\",CHAR(13)&amp;CHAR(10)&amp;\$CV\$1)${it.groupValues[1]}" }
        if ("\$CW\$2" !in fixed) fixed = fixed.replace(OLD_MOUNTAIN) { "IF(\$CW\$2=\"нет\",\"\",${it.groupValues[1]}\$U\$12)" }
        return xml.replaceRange(stamp.range, fixed)
    }

    /** Чтобы добавленные расчёты [calc] поместились в штамп. */
    fun fit(xml: String, calc: CellValue?): String {
        val count = (calc as? CellValue.Text)?.value?.lines()?.size ?: return xml
        val wanted = 15.75 + count * LINE_HEIGHT / STAMP_ROWS
        return ROW.replace(xml) { row ->
            val number = XlsxTemplate.attribute(row.value, "r").toIntOrNull() ?: 0
            val own = HEIGHT.find(row.value)?.groupValues?.get(1)?.toDoubleOrNull()
            when {
                number !in 1..STAMP_ROWS || own != null && own >= wanted -> row.value
                own != null -> row.value.replace(HEIGHT, " ht=\"$wanted\"").let { if ("customHeight=" in it) it else it.replaceFirst("<row", "<row customHeight=\"1\"") }
                else -> row.value.replaceFirst("<row", "<row ht=\"$wanted\" customHeight=\"1\"")
            }
        }
    }
}
