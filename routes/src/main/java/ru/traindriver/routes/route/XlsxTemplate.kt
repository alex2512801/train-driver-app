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
        val targets = TAG.findAll(read("xl/_rels/workbook.xml.rels")).filter { it.groupValues[1] == "Relationship" }
            .associate { attribute(it.value, "Id") to attribute(it.value, "Target") }
        TAG.findAll(read(WORKBOOK)).filter { it.groupValues[1] == "sheet" }.mapNotNull { tag ->
            val target = targets[attribute(tag.value, "r:id")] ?: return@mapNotNull null
            unescape(attribute(tag.value, "name")) to if (target.startsWith("/")) target.drop(1) else "xl/$target"
        }.toMap()
    }

    /** [changes] — лист -> ячейка -> значение. На этих листах и на [recalculated] стираются
     *  сохранённые результаты формул. */
    fun write(out: OutputStream, changes: Map<String, Map<String, CellValue>>, recalculated: Set<String>) {
        val byPath = sheets.entries.associate { it.value to it.key }
        ZipFile(file).use { zip ->
            ZipOutputStream(out).use { result ->
                for (entry in zip.entries()) {
                    val bytes = zip.getInputStream(entry).readBytes()
                    val sheet = byPath[entry.name]
                    result.putNextEntry(ZipEntry(entry.name))
                    result.write(
                        when {
                            entry.name == WORKBOOK -> recalculateOnOpen(bytes.toString(Charsets.UTF_8)).toByteArray()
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

    companion object {
        private const val WORKBOOK = "xl/workbook.xml"
        private val TAG = Regex("<(\\w+)\\b[^>]*>")
        private val ROW = Regex("<row\\b([^>]*?)(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
        private val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
        private val CACHED = Regex("<v\\b[^>]*?(?:/>|>.*?</v>)", RegexOption.DOT_MATCHES_ALL)

        private fun attribute(tag: String, name: String): String =
            Regex("\\s${Regex.escape(name)}=\"([^\"]*)\"").find(tag)?.groupValues?.get(1) ?: ""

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
