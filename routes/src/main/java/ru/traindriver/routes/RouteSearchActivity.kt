package ru.traindriver.routes

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore
import ru.traindriver.routes.route.TripSearch

/** "Поиск": поездки по номеру поезда или электровоза, помощнику, станции, дате. Нажатие открывает поездку. */
class RouteSearchActivity : KeypadEntryActivity() {
    private val field by lazy { findViewById<EditText>(R.id.searchInput) }
    private val dateFormat = MoscowTime.format("dd.MM.yyyy")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_search)
        useKeypadFor(field)
        bindKeypad(emptyList())
        savedInstanceState?.getString(QUERY)?.let { field.setText(it) }
        field.doAfterTextChanged { show() }
        findViewById<Button>(R.id.searchDoneButton).setOnClickListener { finish() }
        goTo(field)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(QUERY, field.text.toString())
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    private fun show() {
        val query = field.text.toString()
        val found = TripSearch.find(RoutesStore.loadAll(this), query)
        val container = findViewById<LinearLayout>(R.id.searchResults)
        container.removeAllViews()
        val count = when {
            query.isBlank() -> "Номер поезда или электровоза, помощник, станция или дата (12.05)"
            found.isEmpty() -> "Ничего не нашлось"
            found.size > SHOWN -> "Нашлось: ${found.size}, показаны последние $SHOWN"
            else -> "Нашлось: ${found.size}"
        }
        container.addView(label(count, R.color.text_label, 14f), margins(bottom = 8))
        for (route in found.take(SHOWN)) container.addView(row(route), margins(bottom = 8))
    }

    private fun row(route: RouteEntry) = TextView(this).apply {
        fun part(name: String, value: String) = if (value.isBlank()) null else "$name $value"
        text = listOf(
            "${dateFormat.format(route.dateMillis)} — ${route.summary()}",
            listOfNotNull(part("Поезд", route.trainNumber), part("электровоз", "${route.locoSeries} ${route.locoNumber}".trim())).joinToString(", "),
            route.assistantDriver
        ).filter { it.isNotBlank() }.joinToString("\n")
        setTextColor(getColor(R.color.text_main))
        typeface = Typeface.MONOSPACE
        textSize = 15f
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setBackgroundResource(R.drawable.bg_header_toggle)
        setOnClickListener { startActivity(Intent(this@RouteSearchActivity, RouteEntryActivity::class.java).putExtra(RouteEntryActivity.EXTRA_ROUTE_ID, route.id)) }
    }

    private companion object {
        const val QUERY = "query"
        const val SHOWN = 50
    }
}
