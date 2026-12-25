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

    /** [changes] — лист -> ячейка -> значение. На этих листах и на [recalculated] стираются
     *  сохранённые результаты формул. Листы [removed] в копию не попадают. */
    fun write(out: OutputStream, changes: Map<String, Map<String, CellValue>>, recalculated: Set<String>, removed: Set<String> = emptySet()) {
        val removedPaths = removed.mapNotNull { sheets[it] }.toSet()
        // Порядок расчёта (calcChain) ссылается и на удалённые листы; Excel составит его заново.
        val dropped = if (removedPaths.isEmpty()) emptySet() else
            removedPaths + removedPaths.map { "${it.substringBeforeLast('/')}/_rels/${it.substringAfterLast('/')}.rels" } + CALC_CHAIN
        val byPath = sheets.entries.associate { it.value to it.key }
        ZipFile(file).use { zip ->
            ZipOutputStream(out).use { result ->
                for (entry in zip.entries()) {
                    if (entry.name in dropped) continue
                    val bytes = zip.getInputStream(entry).readBytes()
                    val sheet = byPath[entry.name]
                    result.putNextEntry(ZipEntry(entry.name))
                    result.write(
                        when {
                            entry.name == WORKBOOK -> recalculateOnOpen(withoutSheets(bytes.toString(Charsets.UTF_8), removed)).toByteArray()
                            entry.name == RELATIONS || entry.name == CONTENT_TYPES -> withoutParts(bytes.toString(Charsets.UTF_8), dropped).toByteArray()
                            sheet != null && (sheet in changes || sheet in recalculated) ->
                                fillSheet(bytes.toString(Charsets.UTF_8), changes[sheet].orEmpty()).toByteArray()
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
        private val DEFINED_NAME = Regex("<definedName\\b([^>]*)>.*?</definedName>", RegexOption.DOT_MATCHES_ALL)
        private val PART = Regex("<(?:Relationship|Override)\\b[^>]*/>")
        private val TAG = Regex("<(\\w+)\\b[^>]*>")
        private val ROW = Regex("<row\\b([^>]*?)(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
        private val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
        private val CACHED = Regex("<v\\b[^>]*?(?:/>|>.*?</v>)", RegexOption.DOT_MATCHES_ALL)

        private fun attribute(tag: String, name: String): String =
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

        internal fun fillSheet(xml: String, changes: Map<String, CellValue>): String {
            val byRow = changes.entries.groupBy { rowOf(it.key) }
            return ROW.replace(xml) { match ->
                val row = attribute("<row ${match.groupValues[1]}>", "r").toInt()
                val left = byRow[row].orEmpty().associate { it.key to it.value }.toMutableMap()
                val cells = CELL.findAll(match.groupValues[2]).map { cell ->
                    val name = attribute("<c ${cell.groupValues[1]}>", "r")
                    val value = left.remove(name)
                    name to when {
                        "<f" in cell.groupValues[2] -> cellXml(name, cell.groupValues[1], CACHED.replace(cell.groupValues[2], ""), null)
                        value != null -> cellXml(name, cell.groupValues[1], content(value), type(value))
                        else -> cell.value
                    }
                }.toMutableList()
                left.filterValues { it != CellValue.Empty }.forEach { (name, value) -> cells.add(name to cellXml(name, "", content(value), type(value))) }
                cells.sortBy { columnOf(it.first) }
                "<row${match.groupValues[1]}>${cells.joinToString("") { it.second }}</row>"
            }
        }

        private fun cellXml(name: String, attributes: String, content: String, type: String?): String {
            val style = attribute("<c $attributes>", "s")
            return "<c r=\"$name\"" + (if (style.isEmpty()) "" else " s=\"$style\"") + (type?.let { " t=\"$it\"" } ?: "") +
                (if (content.isEmpty()) "/>" else ">$content</c>")
        }

        private fun type(value: CellValue): String? = if (value is CellValue.Text) "inlineStr" else null

        private fun content(value: CellValue): String = when (value) {
            is CellValue.Number -> "<v>${value.value.let { if (it == Math.rint(it)) it.toLong().toString() else it.toString() }}</v>"
            is CellValue.Text -> "<is><t xml:space=\"preserve\">${escape(value.value)}</t></is>"
            CellValue.Empty -> ""
        }

        private fun rowOf(cell: String): Int = cell.dropWhile { it.isLetter() }.toInt()

        private fun columnOf(cell: String): Int = cell.takeWhile { it.isLetter() }.fold(0) { sum, letter -> sum * 26 + (letter - 'A' + 1) }

        private fun escape(text: String): String =
            text.filter { it >= ' ' || it == '\n' || it == '\t' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        private fun unescape(text: String): String =
            text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
