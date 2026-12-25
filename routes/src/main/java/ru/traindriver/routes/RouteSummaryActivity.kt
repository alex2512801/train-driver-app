package ru.traindriver.routes

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MonthSummary
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RoutesStore
import kotlin.math.ceil
import kotlin.math.max

/** Сводная за месяц, как лист "Итог". Шапка и столбец с номером и числом стоят на месте,
 *  остальное листается вбок и вниз. */
class RouteSummaryActivity : AppCompatActivity() {

    companion object {
        /** Месяц в виде "2026-09". */
        const val EXTRA_MONTH = "month"
        private const val TEXT_SP = 13f
        private const val PADDING_DP = 6
        private const val HEADER_LINES = 2
        private const val MAX_TITLE_DP = 96
        private const val BORDER = 0xFF444444.toInt()
        private const val HEADER_BACK = 0xFF26323A.toInt()
        private const val EVEN_BACK = 0xFF000000.toInt()
        private const val ODD_BACK = 0xFF161616.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GOOD = 0xFF6BCB8B.toInt()
        private const val BAD = 0xFFFF6B6B.toInt()
    }

    private val paint by lazy {
        Paint().apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, resources.displayMetrics)
        }
    }
    private val density get() = resources.displayMetrics.density
    private val padding get() = (PADDING_DP * density).toInt()
    private val lineHeight get() = ceil(paint.fontSpacing).toInt()
    private val rowHeight get() = lineHeight + 3 * padding
    private val titleHeight get() = lineHeight * HEADER_LINES + 2 * padding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_summary)
        findViewById<Button>(R.id.rsDoneButton).setOnClickListener { finish() }

        val month = intent.getStringExtra(EXTRA_MONTH) ?: run { finish(); return }
        val summary = MonthSummary(RoutesStore.loadAll(this), month, EnergyNormTable.load(this))
        if (summary.legs.isEmpty()) { finish(); return }
        findViewById<TextView>(R.id.rsHeaderText).text = "Итог: ${MonthSplit.title(month).lowercase()} ${month.take(4)}"
        findViewById<TextView>(R.id.rsNoteText).text = summary.note()
        show(summary)
    }

    private fun show(summary: MonthSummary) {
        val day = MoscowTime.format("dd.MM")
        val names = summary.legs.mapIndexed { i, leg -> "${i + 1}.  ${day.format(leg.route.dateMillis)}" }
        val nameWidth = width(names + "Всего")
        val left = findViewById<LinearLayout>(R.id.rsNames)
        findViewById<LinearLayout>(R.id.rsCorner).addView(cell("Число", nameWidth, lineHeight + padding + titleHeight, HEADER_BACK))
        names.forEachIndexed { i, name -> left.addView(cell(name, nameWidth, rowHeight, back(i))) }
        left.addView(cell("Всего", nameWidth, rowHeight, HEADER_BACK))

        val header = findViewById<LinearLayout>(R.id.rsHeader)
        val body = findViewById<LinearLayout>(R.id.rsBody)
        val columns = summary.columns()
        var i = 0
        while (i < columns.size) {
            // Соседние столбцы одной группы — под общим заголовком.
            var end = i + 1
            while (columns[i].group.isNotEmpty() && end < columns.size && columns[end].group == columns[i].group) end++
            val group = columns.subList(i, end)
            val widths = group.map { max(width(it.cells + it.total), titleWidth(it.title)) }.toMutableList()
            val missing = width(listOf(group[0].group)) - widths.sum()
            if (missing > 0) widths[widths.lastIndex] += missing
            val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val titles = LinearLayout(this).apply { isBaselineAligned = false }
            if (group[0].group.isEmpty()) {
                titles.addView(cell(group[0].title, widths[0], lineHeight + padding + titleHeight, HEADER_BACK, lines = HEADER_LINES + 1))
            } else {
                block.addView(cell(group[0].group, widths.sum(), lineHeight + padding, HEADER_BACK))
                group.forEachIndexed { k, column -> titles.addView(cell(column.title, widths[k], titleHeight, HEADER_BACK, lines = HEADER_LINES)) }
            }
            block.addView(titles)
            header.addView(block)
            group.forEachIndexed { k, column -> body.addView(columnView(column, widths[k])) }
            i = end
        }
        synchronize(findViewById(R.id.rsHeaderScroll), findViewById(R.id.rsBodyScroll))
    }

    private fun columnView(column: MonthSummary.Column, width: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        fun color(text: String) = if (column.title != MonthSummary.SAVING || text.isEmpty()) WHITE else if (text.first() in "-−") BAD else GOOD
        column.cells.forEachIndexed { row, text -> addView(cell(text, width, rowHeight, back(row), color(text))) }
        addView(cell(column.total, width, rowHeight, HEADER_BACK, color(column.total)))
    }

    private fun back(row: Int) = if (row % 2 == 0) EVEN_BACK else ODD_BACK

    private fun width(texts: List<String>): Int = ceil(texts.maxOf { paint.measureText(it) }).toInt() + 2 * padding + 2

    /** Заголовок переносится по словам; столбец не уже самого длинного слова. */
    private fun titleWidth(title: String): Int {
        val longestWord = width(title.split(" "))
        val perLine = (paint.measureText(title) / HEADER_LINES * 1.4f).toInt() + 2 * padding
        return if (title.contains(' ')) max(longestWord, minOf(perLine, (MAX_TITLE_DP * density).toInt())) else longestWord
    }

    private fun cell(content: String, width: Int, height: Int, back: Int, color: Int = WHITE, lines: Int = 1) = TextView(this).apply {
        text = content
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
        if (back == HEADER_BACK) typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = lines
        includeFontPadding = false
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(back)
            setStroke(1, BORDER)
        }
        layoutParams = LinearLayout.LayoutParams(width, height)
    }

    private fun synchronize(header: HorizontalScrollView, body: HorizontalScrollView) {
        header.setOnScrollChangeListener { _, x, _, _, _ -> body.scrollTo(x, 0) }
        body.setOnScrollChangeListener { _, x, _, _, _ -> header.scrollTo(x, 0) }
    }
}
