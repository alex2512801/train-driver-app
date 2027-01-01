package ru.traindriver.routes.route

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Значение ячейки: число, текст или пусто. */
sealed class CellValue {
    data class Number(val value: Double) : CellValue()
    data class Text(val value: String) : CellValue()
    object Empty : CellValue()
    /** Формула взамен той, что в ячейке: остальные формулы не меняются. */
    data class Formula(val value: String) : CellValue()
    /** [value] с оформлением, как у ячейки [model] этого же листа. */
    data class Styled(val value: CellValue, val model: String) : CellValue()
}

/** Копия таблицы .xlsx с новыми значениями в ячейках: оформление, списки и формулы остаются
 *  какими были. Ячейки с формулами не перезаписываются, а их прежние результаты стираются —
 *  таблица пересчитает всё сама, когда её откроют. */
class XlsxTemplate(private val file: File) {

    /** Имя листа -> файл внутри .xlsx. */
    val sheets: Map<String, String> = ZipFile(file).use { zip ->
        fun read(name: String) = zip.getInputStream(requireNotNull(zip.getEntry(name)) { name }).readBytes().toString(Charsets.UTF_8)
        val targets = TAG.findAll(read(RELATIONS)).filter { it.groupValues[1] == "Relationship" }
            .associate { attribute(it.value, "Id") to attribute(it.value, "Target") }
        TAG.findAll(read(WORKBOOK)).filter { it.groupValues[1] == "sheet" }.mapNotNull { tag ->
            val target = targets[attribute(tag.value, "r:id")] ?: return@mapNotNull null
            unescape(attribute(tag.value, "name")) to if (target.startsWith("/")) target.drop(1) else "xl/$target"
        }.toMap()
    }

    /** Файл внутри .xlsx текстом; null — такого нет. */
    fun part(path: String): String? = ZipFile(file).use { zip -> zip.getEntry(path)?.let { zip.getInputStream(it).readBytes().toString(Charsets.UTF_8) } }

    /** Строки, на которые ячейки ссылаются по номеру, вместе с оформлением внутри них. */
    fun sharedItems(): List<String> = SHARED_ITEM.findAll(part(SHARED_STRINGS) ?: "").map { it.groupValues[1] }.toList()

    /** Пометки программы: лист -> чем он заполнен. Хранятся скрытыми именами книги, на листах их не видно. */
    val marks: Map<String, String> by lazy {
        DEFINED_NAME.findAll(part(WORKBOOK) ?: "").mapNotNull { match ->
            val name = attribute("<n ${match.groupValues[1]}>", "name")
            if (name.startsWith(MARK)) name.removePrefix(MARK) to unescape(match.groupValues[2]).trim('"') else null
        }.toMap()
    }

    /** [changes] — лист -> ячейка -> значение. На этих листах и на [recalculated] стираются
     *  сохранённые результаты формул. Листы [removed] в копию не попадают.
     *  [added] — новые листы для поездок: имя -> содержимое, [styles] — оформление с учётом этих листов.
     *  Лист поездки (его имя — число) заодно проходит через [StripRepair], [CommentRepair], [StampRepair] и [NormRepair].
     *  [marked] — новые пометки, см. [marks]; прежние остаются, если лист не удалён. */
    fun write(
        out: OutputStream, changes: Map<String, Map<String, CellValue>>, recalculated: Set<String>, removed: Set<String> = emptySet(),
        added: Map<String, String> = emptyMap(), styles: String? = null, marked: Map<String, String> = emptyMap()
    ) {
        val removedPaths = removed.mapNotNull { sheets[it] }.toSet()
        val allMarks = marks.filterKeys { it !in removed } + marked
        // Порядок расчёта (calcChain) ссылается и на удалённые листы; Excel составит его заново.
        val dropped = if (removedPaths.isEmpty() && added.isEmpty()) emptySet() else
            removedPaths + removedPaths.map { "${it.substringBeforeLast('/')}/_rels/${it.substringAfterLast('/')}.rels" } + CALC_CHAIN
        val byPath = sheets.entries.associate { it.value to it.key }
        ZipFile(file).use { zip ->
            val taken = zip.entries().asSequence().map { it.name }.toSet()
            val free = generateSequence(1) { it + 1 }.map { "worksheets/sheet$it.xml" }.filter { "xl/$it" !in taken }.iterator()
            val addedPaths = added.keys.associateWith { free.next() }
            ZipOutputStream(out).use { result ->
                for ((name, xml) in added) {
                    result.putNextEntry(ZipEntry("xl/${addedPaths[name]}"))
                    result.write(tripSheet(xml, changes[name].orEmpty()).toByteArray())
                    result.closeEntry()
                }
                for (entry in zip.entries()) {
                    if (entry.name in dropped) continue
                    val bytes = zip.getInputStream(entry).readBytes()
                    val sheet = byPath[entry.name]
                    result.putNextEntry(ZipEntry(entry.name))
                    result.write(
                        when {
                            entry.name == WORKBOOK -> recalculateOnOpen(withMarks(withSheets(withoutSheets(bytes.toString(Charsets.UTF_8), removed), added.keys), allMarks)).toByteArray()
                            entry.name == RELATIONS -> withoutParts(bytes.toString(Charsets.UTF_8), dropped).replaceFirst("</Relationships>", addedPaths.entries.joinToString("") { (name, path) ->
                                "<Relationship Id=\"${relation(name)}\" Type=\"$SHEET_RELATION\" Target=\"$path\"/>"
                            } + "</Relationships>").toByteArray()
                            entry.name == CONTENT_TYPES -> withoutParts(bytes.toString(Charsets.UTF_8), dropped).replaceFirst("</Types>", addedPaths.values.joinToString("") { path ->
                                "<Override PartName=\"/xl/$path\" ContentType=\"$SHEET_TYPE\"/>"
                            } + "</Types>").toByteArray()
                            entry.name == STYLES && styles != null -> styles.toByteArray()
                            sheet != null && (sheet in changes || sheet in recalculated) ->
                                bytes.toString(Charsets.UTF_8).let { if (sheet.toIntOrNull() != null) tripSheet(it, changes[sheet].orEmpty()) else fillSheet(it, changes[sheet].orEmpty()) }.toByteArray()
                            else -> bytes
                        }
                    )
                    result.closeEntry()
                }
            }
        }
    }

    /** Значения ячеек [wanted] (null — всех) на листах [names]; пустых ячеек в ответе нет. У формул берётся
     *  сохранённый результат. */
    fun read(names: List<String>, wanted: Set<String>? = null): Map<String, Map<String, CellValue>> = ZipFile(file).use { zip ->
        fun text(path: String) = zip.getEntry(path)?.let { zip.getInputStream(it).readBytes().toString(Charsets.UTF_8) }
        val shared = SHARED_ITEM.findAll(text(SHARED_STRINGS) ?: "").map { plainText(it.groupValues[1]) }.toList()
        names.associateWith { name ->
            val cells = mutableMapOf<String, CellValue>()
            for (match in CELL.findAll(text(sheets.getValue(name)) ?: "")) {
                val tag = "<c ${match.groupValues[1]}>"
                val cell = attribute(tag, "r")
                if (wanted == null || cell in wanted) value(attribute(tag, "t"), match.groupValues[2], shared)?.let { cells[cell] = it }
            }
            cells
        }
    }

    companion object {
        const val STYLES = "xl/styles.xml"
        private const val MARK = "marshruty_"
        private const val SHEET_RELATION = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet"
        private const val SHEET_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"
        private const val SHARED_STRINGS = "xl/sharedStrings.xml"
        private val SHARED_ITEM = Regex("<si\\b[^>]*?(?:/>|>(.*?)</si>)", RegexOption.DOT_MATCHES_ALL)
        /** Подсказки произношения внутри строки в сам текст не входят. */
        private val PHONETIC = Regex("<rPh\\b.*?</rPh>", RegexOption.DOT_MATCHES_ALL)
        private val TEXT = Regex("<t\\b[^>]*?(?:/>|>(.*?)</t>)", RegexOption.DOT_MATCHES_ALL)
        private val VALUE = Regex("<v\\b[^>]*>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)

        private fun plainText(xml: String): String = clean(TEXT.findAll(PHONETIC.replace(xml, "")).joinToString("") { it.groupValues[1] })

        private fun clean(text: String): String = unescape(text).replace("_x000D_", "").replace("\r", "").trim()

        private fun value(type: String, content: String, shared: List<String>): CellValue? {
            val raw = VALUE.find(content)?.groupValues?.get(1)
            val text = when (type) {
                "s" -> raw?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }
                "inlineStr" -> plainText(content)
                "str" -> raw?.let { clean(it) }
                "e", "b" -> null
                else -> return raw?.trim()?.toDoubleOrNull()?.let { CellValue.Number(it) }
            }
            return if (text.isNullOrEmpty()) null else CellValue.Text(text)
        }

        private const val WORKBOOK = "xl/workbook.xml"
        private const val RELATIONS = "xl/_rels/workbook.xml.rels"
        private const val CONTENT_TYPES = "[Content_Types].xml"
        private const val CALC_CHAIN = "xl/calcChain.xml"
        private val SHEET = Regex("<sheet\\b[^>]*/>")
        private val DEFINED_NAME = Regex("<definedName\\b([^>]*)>(.*?)</definedName>", RegexOption.DOT_MATCHES_ALL)
        private val PART = Regex("<(?:Relationship|Override)\\b[^>]*/>")
        private val TAG = Regex("<(\\w+)\\b[^>]*>")
        private val ROW = Regex("<row\\b([^>]*?)(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
        internal val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
        private val CACHED = Regex("<v\\b[^>]*?(?:/>|>.*?</v>)", RegexOption.DOT_MATCHES_ALL)

        internal fun attribute(tag: String, name: String): String =
            Regex("\\s${Regex.escape(name)}=\"([^\"]*)\"").find(tag)?.groupValues?.get(1) ?: ""

        /** Книга без листов [removed]. Имена и открытая вкладка ссылаются на листы по порядковому
         *  номеру, поэтому номера оставшихся сдвигаются. */
        private fun withoutSheets(xml: String, removed: Set<String>): String {
            if (removed.isEmpty()) return xml
            val names = SHEET.findAll(xml).map { unescape(attribute(it.value, "name")) }.toList()
            val left = names.filter { it !in removed }
            fun moved(index: String): Int = index.toIntOrNull()?.let { names.getOrNull(it) }?.let { left.indexOf(it) } ?: -1
            return xml.replace(SHEET) { if (unescape(attribute(it.value, "name")) in removed) "" else it.value }
                .replace(DEFINED_NAME) {
                    val own = attribute("<n ${it.groupValues[1]}>", "localSheetId")
                    when {
                        own.isEmpty() -> it.value
                        moved(own) < 0 -> ""
                        else -> it.value.replaceFirst("localSheetId=\"$own\"", "localSheetId=\"${moved(own)}\"")
                    }
                }
                .replace("<definedNames></definedNames>", "")
                .replace(Regex("\\b(activeTab|firstSheet)=\"(\\d+)\"")) { "${it.groupValues[1]}=\"${moved(it.groupValues[2]).coerceAtLeast(0)}\"" }
        }

        private fun relation(sheet: String) = "rIdMarshruty$sheet"

        /** Книга с новыми листами [added] сразу после последней поездки. */
        private fun withSheets(xml: String, added: Set<String>): String {
            if (added.isEmpty()) return xml
            val all = SHEET.findAll(xml).toList()
            val at = all.indexOfLast { attribute(it.value, "name").toIntOrNull() != null } + 1
            val firstId = all.maxOf { attribute(it.value, "sheetId").toInt() } + 1
            val new = added.withIndex().joinToString("") { (i, name) -> "<sheet name=\"$name\" sheetId=\"${firstId + i}\" r:id=\"${relation(name)}\"/>" }
            val place = all.getOrNull(at)?.range?.first ?: (all.last().range.last + 1)
            return (xml.substring(0, place) + new + xml.substring(place))
                .replace(Regex("\\b(localSheetId|activeTab|firstSheet)=\"(\\d+)\"")) {
                    val index = it.groupValues[2].toInt()
                    "${it.groupValues[1]}=\"${if (index >= at) index + added.size else index}\""
                }
        }

        private fun withMarks(xml: String, marks: Map<String, String>): String {
            val clean = xml.replace(DEFINED_NAME) { if (attribute("<n ${it.groupValues[1]}>", "name").startsWith(MARK)) "" else it.value }
            if (marks.isEmpty()) return clean
            val names = marks.entries.joinToString("") { (sheet, value) -> "<definedName name=\"$MARK$sheet\" hidden=\"1\">\"${escape(value)}\"</definedName>" }
            return if ("</definedNames>" in clean) clean.replaceFirst("</definedNames>", "$names</definedNames>")
            else clean.replaceFirst("</sheets>", "</sheets><definedNames>$names</definedNames>")
        }

        /** Список частей файла без [dropped]: пути там записаны от корня или от папки xl. */
        private fun withoutParts(xml: String, dropped: Set<String>): String = xml.replace(PART) { part ->
            val path = attribute(part.value, "PartName").ifEmpty { attribute(part.value, "Target") }
            if (path.removePrefix("/") in dropped || "xl/$path" in dropped) "" else part.value
        }

        private fun recalculateOnOpen(xml: String): String = when {
            "fullCalcOnLoad" in xml -> xml
            "<calcPr" in xml -> xml.replaceFirst("<calcPr", "<calcPr fullCalcOnLoad=\"1\"")
            else -> xml.replaceFirst("</workbook>", "<calcPr fullCalcOnLoad=\"1\"/></workbook>")
        }

        private fun tripSheet(xml: String, changes: Map<String, CellValue>) = NormRepair.repair(StampRepair.fit(fillSheet(StampRepair.repair(CommentRepair.repair(StripRepair.repair(xml))), changes), changes[StampRepair.BRAKE_CALC]))

        internal fun fillSheet(xml: String, changes: Map<String, CellValue>): String {
            val models = changes.values.mapNotNull { (it as? CellValue.Styled)?.model }.toSet()
            val styles = if (models.isEmpty()) emptyMap() else CELL.findAll(xml).map { "<c ${it.groupValues[1]}>" }
                .filter { attribute(it, "r") in models }.associate { attribute(it, "r") to attribute(it, "s") }
            fun attributes(value: CellValue, own: String) = styles[(value as? CellValue.Styled)?.model]?.takeIf { it.isNotEmpty() }?.let { "s=\"$it\"" } ?: own
            val byRow = changes.entries.groupBy { rowOf(it.key) }
            return ROW.replace(xml) { match ->
                val row = attribute("<row ${match.groupValues[1]}>", "r").toInt()
                val left = byRow[row].orEmpty().associate { it.key to it.value }.toMutableMap()
                val cells = CELL.findAll(match.groupValues[2]).map { cell ->
                    val name = attribute("<c ${cell.groupValues[1]}>", "r")
                    val value = left.remove(name)
                    name to when {
                        "<f" in cell.groupValues[2] && value is CellValue.Formula -> cellXml(name, cell.groupValues[1], content(value), null)
                        "<f" in cell.groupValues[2] -> cellXml(name, cell.groupValues[1], CACHED.replace(cell.groupValues[2], ""), null)
                        value != null -> cellXml(name, attributes(value, cell.groupValues[1]), content(value), type(value))
                        else -> cell.value
                    }
                }.toMutableList()
                left.filterValues { it != CellValue.Empty }.forEach { (name, value) -> cells.add(name to cellXml(name, attributes(value, ""), content(value), type(value))) }
                cells.sortBy { columnOf(it.first) }
                "<row${match.groupValues[1]}>${cells.joinToString("") { it.second }}</row>"
            }
        }

        private fun cellXml(name: String, attributes: String, content: String, type: String?): String {
            val style = attribute("<c $attributes>", "s")
            return "<c r=\"$name\"" + (if (style.isEmpty()) "" else " s=\"$style\"") + (type?.let { " t=\"$it\"" } ?: "") +
                (if (content.isEmpty()) "/>" else ">$content</c>")
        }

        private fun type(value: CellValue): String? = when (value) {
            is CellValue.Text -> "inlineStr"
            is CellValue.Styled -> type(value.value)
            else -> null
        }

        private fun content(value: CellValue): String = when (value) {
            is CellValue.Number -> "<v>${value.value.let { if (it == Math.rint(it)) it.toLong().toString() else it.toString() }}</v>"
            is CellValue.Text -> "<is><t xml:space=\"preserve\">${escape(value.value)}</t></is>"
            is CellValue.Formula -> "<f>${escape(value.value)}</f>"
            is CellValue.Styled -> content(value.value)
            CellValue.Empty -> ""
        }

        private fun rowOf(cell: String): Int = cell.dropWhile { it.isLetter() }.toInt()

        private fun columnOf(cell: String): Int = cell.takeWhile { it.isLetter() }.fold(0) { sum, letter -> sum * 26 + (letter - 'A' + 1) }

        internal fun escape(text: String): String =
            text.filter { it >= ' ' || it == '\n' || it == '\t' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        private fun unescape(text: String): String =
            text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
