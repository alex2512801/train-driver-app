package ru.traindriver.routes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView
import android.widget.Toast
import ru.traindriver.routes.route.EmmReport

private const val EMPTY = "не заполнено"

/** Разделы, где только читают: заголовок, под ним рамки со строками "что — сколько". */
fun LinearLayout.addSection(section: EmmReport.Section, valueWeight: Float = 1f) {
    addTitle(section.title)
    if (section.cards.isEmpty()) addView(context.label(EMPTY, R.color.missing, 16f))
    for (card in section.cards) addView(cardView(card, valueWeight = valueWeight), context.margins(bottom = 6))
}

fun LinearLayout.addTitle(title: String) = addView(context.label(title, R.color.accent, 14f, bold = true), context.margins(top = 10, bottom = 4))

/** Рамка; [emphasized] — подпись строки, которую надо выделить цветом; [valueWeight] — во сколько раз
 *  столбец значений шире подписей. */
fun LinearLayout.cardView(card: EmmReport.Card, emphasized: String? = null, valueWeight: Float = 1f): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setBackgroundResource(R.drawable.bg_header_toggle)
    setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
    card.columns?.let { return@apply addTwoColumns(card, it) }
    if (card.title.isNotEmpty()) addView(context.label(card.title, R.color.text_main, 18f, bold = true))
    if (card.stops.isNotEmpty()) addStops(card.stops)
    for (line in card.lines) addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, context.dp(3), 0, context.dp(3))
        addView(context.label(line.label, R.color.text_label, 15f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val missing = line.value.isBlank()
        val color = if (missing) R.color.missing else if (line.label == emphasized || line.value.endsWith("!")) R.color.accent else R.color.text_main
        addView(context.label(if (missing) EMPTY else line.value, color, if (missing) 14f else if (valueWeight > 1) 17f else 19f, bold = !missing).apply { gravity = Gravity.END },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, valueWeight).apply { marginStart = context.dp(8) })
    })
}

/** Стоянки станции: названия столбцов один раз сверху, под ними время. Стоянки на перегоне —
 *  под своей надписью, чтобы их не записали на станцию. */
private fun LinearLayout.addStops(stops: List<EmmReport.StopLine>) {
    fun row(place: TextView, arrival: TextView, departure: TextView, idle: TextView) = addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, context.dp(3), 0, context.dp(3))
        idle.gravity = Gravity.END
        for ((view, weight) in listOf(place to 1.25f, arrival to 0.8f, departure to 0.8f, idle to 1.6f)) addView(view, LinearLayout.LayoutParams(0, WRAP_CONTENT, weight))
    })
    fun title(text: String) = context.label(text, R.color.text_label, 14f)
    fun value(text: String?) = if (text != null && text.isBlank()) context.label("нет", R.color.missing, 14f) else context.label(text ?: "—", R.color.text_main, 17f, bold = text != null)
    row(title(""), title("Приб."), title("Отпр."), title("Стоянка"))
    stops.forEachIndexed { i, stop ->
        if (stop.between && stops.getOrNull(i - 1)?.between != true) addView(context.label("на перегоне:", R.color.warning, 15f, bold = true), context.margins(top = 4))
        row(context.label(stop.place, R.color.text_main, 15f), value(stop.arrival), value(stop.departure), value(stop.idle).apply { textSize = 15f })
    }
}

/** Нажатие на число кладёт его в буфер обмена: отсюда его вставляют в электронный маршрут. */
private fun TextView.copyOnTap(number: String) {
    foreground = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).run { getDrawable(0).also { recycle() } }
    contentDescription = "$number, нажмите, чтобы скопировать"
    setOnClickListener {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Показание", number))
        Toast.makeText(context, "Скопировано: $number", Toast.LENGTH_SHORT).show()
    }
}

/** Заголовок рамки и названия столбцов — в одной строке, между столбцами черта, чтобы числа не сливались. */
private fun LinearLayout.addTwoColumns(card: EmmReport.Card, columns: Pair<String, String>) {
    fun row(name: TextView, first: TextView, second: TextView) = addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        for (value in listOf(first, second)) {
            addView(View(context).apply { setBackgroundColor(context.getColor(R.color.text_label)) }, LinearLayout.LayoutParams(context.dp(1), MATCH_PARENT))
            value.gravity = Gravity.END
            value.maxLines = 1
            value.setPadding(0, context.dp(8), context.dp(if (value === first) 10 else 0), context.dp(8))
            addView(value, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.1f))
        }
    })
    fun value(text: String) = if (text.isBlank()) context.label("нет", R.color.missing, 14f) else context.label(text, R.color.text_main, 18f, bold = true).apply { copyOnTap(text) }
    row(context.label(card.title, R.color.text_main, 18f, bold = true), context.label(columns.first, R.color.text_label, 15f), context.label(columns.second, R.color.text_label, 15f))
    for (line in card.lines) row(context.label(line.label, R.color.text_label, 15f), value(line.value), value(line.second))
}

fun Context.label(content: String, color: Int, size: Float, bold: Boolean = false) = TextView(this).apply {
    text = content
    setTextColor(getColor(color))
    textSize = size
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

fun Context.margins(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(top), 0, dp(bottom)) }

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
