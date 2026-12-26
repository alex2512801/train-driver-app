package ru.traindriver.routes.route

/** Переносит листы из одной книги в другую. Ячейки ссылаются на шрифты, рамки, цвета и тексты по
 *  номерам, а в каждой книге номера свои, поэтому оформление образца добавляется к имеющемуся. */
class SheetCopier(target: XlsxTemplate, private val source: XlsxTemplate) {
    private val targetStyles = target.part(XlsxTemplate.STYLES) ?: ""
    private val sourceStyles = source.part(XlsxTemplate.STYLES) ?: ""
    private val same = targetStyles == sourceStyles
    private val shared by lazy { source.sharedItems() }

    /** Список одинаковых по устройству элементов: шрифты, заливки… Чего нет, то дописывается в конец. */
    private inner class Pool(private val list: String, element: String) {
        private val item = Regex("<$element\\b[^>]*?(?:/>|>.*?</$element>)", RegexOption.DOT_MATCHES_ALL)
        private val whole = Regex("<$list\\b([^>]*?)(?:/>|>(.*?)</$list>)", RegexOption.DOT_MATCHES_ALL)
        private fun items(styles: String) = whole.find(styles)?.let { found -> item.findAll(found.groupValues[2]).map { it.value }.toList() } ?: emptyList()
        val own = items(targetStyles).toMutableList()
        private val index = HashMap<String, Int>().also { for ((i, xml) in own.withIndex()) it.putIfAbsent(xml, i) }
        val foreign = items(sourceStyles)

        fun add(xml: String): Int = index.getOrPut(xml) { own.add(xml); own.size - 1 }

        fun into(styles: String): String {
            if (own.isEmpty()) return styles
            val xml = "<$list count=\"${own.size}\">${own.joinToString("")}</$list>"
            return whole.find(styles)?.let { styles.replaceRange(it.range, xml) } ?: styles.first(Regex("<styleSheet\\b[^>]*>")) { it.value + xml }
        }
    }

    private val formats = Pool("numFmts", "numFmt")
    private val fonts = Pool("fonts", "font")
    private val fills = Pool("fills", "fill")
    private val borders = Pool("borders", "border")
    private val cells = Pool("cellXfs", "xf")
    private val conditions = Pool("dxfs", "dxf")

    private fun formatId(id: String): String {
        if (id.toInt() < FIRST_OWN_FORMAT) return id
        val code = formats.foreign.find { XlsxTemplate.attribute(it, "numFmtId") == id }?.let { XlsxTemplate.attribute(it, "formatCode") } ?: return "0"
        formats.own.find { XlsxTemplate.attribute(it, "formatCode") == code }?.let { return XlsxTemplate.attribute(it, "numFmtId") }
        val next = maxOf(FIRST_OWN_FORMAT, (formats.own.maxOfOrNull { XlsxTemplate.attribute(it, "numFmtId").toInt() } ?: 0) + 1)
        formats.add("<numFmt numFmtId=\"$next\" formatCode=\"$code\"/>")
        return "$next"
    }

    private val cellStyle: List<Int> by lazy {
        cells.foreign.map { xf ->
            fun replaced(xml: String, name: String, new: (String) -> Any) = xml.first(Regex("\\b$name=\"(\\d+)\"")) { "$name=\"${new(it.groupValues[1])}\"" }
            fun Pool.moved(id: String) = foreign.getOrNull(id.toInt())?.let { add(it) } ?: 0
            cells.add(replaced(replaced(replaced(replaced(replaced(xf, "numFmtId", ::formatId), "fontId") { fonts.moved(it) }, "fillId") { fills.moved(it) }, "borderId") { borders.moved(it) }, "xfId") { 0 })
        }
    }
    private val condition: List<Int> by lazy { conditions.foreign.map { conditions.add(it) } }

    /** Лист [name] образца, готовый к вставке. */
    fun sheet(name: String): String {
        val xml = requireNotNull(source.part(source.sheets.getValue(name)))
        val inline = xml.replace(XlsxTemplate.CELL) { cell ->
            val attributes = cell.groupValues[1]
            if (XlsxTemplate.attribute("<c $attributes>", "t") != "s") cell.value else {
                val text = SHARED_INDEX.find(cell.groupValues[2])?.groupValues?.get(1)?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                "<c${attributes.replace(" t=\"s\"", " t=\"inlineStr\"")}><is>$text</is></c>"
            }
        }
        // Настройки принтера и прочие вложения лежат в отдельных файлах, их лист теряет.
        val alone = inline.replace(PAGE_SETUP) { it.value.replace(RELATION, "") }.replace(LINKED, "").replace(" tabSelected=\"1\"", "")
        if (same) return alone
        return alone.replace(STYLED) { tag ->
            tag.value.first(if (tag.groupValues[1] == "col") COLUMN_STYLE else CELL_STYLE) { " ${it.groupValues[1]}=\"${cellStyle.getOrElse(it.groupValues[2].toInt()) { 0 }}\"" }
        }.replace(CONDITION) { "dxfId=\"${condition.getOrElse(it.groupValues[1].toInt()) { 0 }}\"" }
    }

    /** Оформление книги после всех [sheet]; null — не изменилось. */
    fun styles(): String? = if (same) null else listOf(formats, fonts, fills, borders, cells, conditions).fold(targetStyles) { styles, pool -> pool.into(styles) }

    /** Заменить только первое совпадение. */
    private fun String.first(what: Regex, new: (MatchResult) -> String): String = what.find(this)?.let { replaceRange(it.range, new(it)) } ?: this

    private companion object {
        const val FIRST_OWN_FORMAT = 164
        val SHARED_INDEX = Regex("<v\\b[^>]*>\\s*(\\d+)\\s*</v>")
        val PAGE_SETUP = Regex("<pageSetup\\b[^>]*>")
        val RELATION = Regex("\\sr:id=\"[^\"]*\"")
        val LINKED = Regex("<(?!pageSetup\\b)\\w+\\b[^>]*\\sr:id=\"[^\"]*\"[^>]*/>")
        val STYLED = Regex("<(c|row|col)\\b[^>]*>")
        val CELL_STYLE = Regex("\\s(s)=\"(\\d+)\"")
        val COLUMN_STYLE = Regex("\\s(style)=\"(\\d+)\"")
        val CONDITION = Regex("\\bdxfId=\"(\\d+)\"")
    }
}
