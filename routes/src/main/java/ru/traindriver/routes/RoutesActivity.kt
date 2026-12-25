package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore
import ru.traindriver.routes.route.TripReport
import ru.traindriver.routes.route.WorkTime

/**
 * "Маршруты" — один из двух экранов стартового меню приложения (RoutesLauncherActivity, рядом
 * с "Новый маршрут" — машинист: "новый маршрут — кнопка, рядом кнопка «Маршруты», уже которые
 * есть"). Тут только список уже заполненных записей, нажатие на запись открывает её же на
 * редактирование (RouteEntryActivity). См. doc-комментарий в RouteEntry.kt про сами поля
 * записи.
 */
class RoutesActivity : AppCompatActivity() {

    private val dateFormat = MoscowTime.format("dd.MM.yyyy")
    private val monthFormat = MoscowTime.format("LLLL yyyy")
    private val excel = ExcelExport(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_routes)
        hideSystemUi()

        findViewById<Button>(R.id.routesCloseButton).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun refreshList() {
        val container = findViewById<LinearLayout>(R.id.routesListContainer)
        container.removeAllViews()
        val routes = RoutesStore.loadAll(this)
        findViewById<TextView>(R.id.routesEmptyText).visibility =
            if (routes.isEmpty()) View.VISIBLE else View.GONE

        var month = ""
        for (route in routes) {
            val routeMonth = monthFormat.format(route.dateMillis)
            if (routeMonth != month) {
                month = routeMonth
                val monthRoutes = routes.filter { monthFormat.format(it.dateMillis) == routeMonth }
                container.addView(monthHeader(month, monthRoutes))
                container.addView(excelButton(MoscowTime.format("yyyy-MM").format(route.dateMillis), monthRoutes))
            }
            val row = TextView(this).apply {
                text = "${dateFormat.format(route.dateMillis)} — ${route.summary()}" +
                    (route.workMinutes()?.let { "\nРабочее время: ${WorkTime.format(it)}" } ?: "")
                setTextColor(0xFFFFFFFF.toInt())
                typeface = android.graphics.Typeface.MONOSPACE
                textSize = 15f
                setPadding(12, 14, 12, 14)
                setBackgroundResource(R.drawable.bg_header_toggle)
                setOnClickListener {
                    val intent = Intent(this@RoutesActivity, RouteEntryActivity::class.java)
                    intent.putExtra(RouteEntryActivity.EXTRA_ROUTE_ID, route.id)
                    startActivity(intent)
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = 10
            container.addView(row, params)
        }
    }

    private fun excelButton(month: String, routes: List<RouteEntry>): Button =
        Button(android.view.ContextThemeWrapper(this, R.style.HeaderToggleButton), null, 0, R.style.HeaderToggleButton).apply {
            text = "Excel за месяц"
            tag = "excel $month"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
            setOnClickListener { excel.start(month, routes) }
        }

    /** Итог за месяц. Поездки без явки или сдачи в сумму не попадают — их число показано
     *  отдельно, чтобы неполный итог не выглядел полным. */
    private fun monthHeader(month: String, routes: List<RouteEntry>): TextView {
        val lines = listOf(month.replaceFirstChar { it.uppercase() }) + TripReport.month(routes, EnergyNormTable.load(this))
        return TextView(this).apply {
            text = lines.joinToString("\n")
            setTextColor(0xFF5AAADC.toInt())
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 14f
            setPadding(12, 24, 12, 14)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }
}
