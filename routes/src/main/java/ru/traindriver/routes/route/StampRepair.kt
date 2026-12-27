package ru.traindriver.routes.route

/** Строка штампа (AG1) "Справку… передал" берёт номер поезда и нажатие первой справки. Если передали другую,
 *  они пишутся в [TRAIN] и [FORCE]; пустые ячейки — всё как было. Столбцы скрытые, см. [StripRepair]. */
object StampRepair {
    const val TRAIN = "CT1"
    const val FORCE = "CU1"
    private val OLD_TRAIN = Regex("\\\$E\\\$4(&amp;(?:\"|&quot;) тормозами)")
    private val OLD_FORCE = Regex("\\\$U\\\$31(&amp;(?:\"|&quot;) передал)")
    private val STAMP = Regex("<c\\b[^>]*\\br=\"AG1\"[^>/]*>.*?</c>", RegexOption.DOT_MATCHES_ALL)
    private val OCCUPIED = Regex("<c\\b[^>]*\\br=\"(?:$TRAIN|$FORCE)\"[^>/]*>")

    fun repair(xml: String): String {
        val stamp = STAMP.find(xml) ?: return xml
        if (!OLD_TRAIN.containsMatchIn(stamp.value) || !OLD_FORCE.containsMatchIn(stamp.value) || OCCUPIED.containsMatchIn(xml)) return xml
        val fixed = stamp.value
            .replace(OLD_TRAIN) { "IF(\$CT\$1=\"\",\$E\$4,\$CT\$1)${it.groupValues[1]}" }
            .replace(OLD_FORCE) { "IF(\$CU\$1=\"\",\$U\$31,\$CU\$1)${it.groupValues[1]}" }
        return xml.replaceRange(stamp.range, fixed)
    }
}
