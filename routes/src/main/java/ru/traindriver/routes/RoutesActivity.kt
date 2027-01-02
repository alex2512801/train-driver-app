package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.MonthHoursStore
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore
import ru.traindriver.routes.route.TripReport
import ru.traindriver.routes.route.WholeTrip
import ru.traindriver.routes.route.WorkTime

/**
 * "Маршруты" — один из двух экранов стартового меню приложения (RoutesLauncherActivity, рядом
 * с "Новый маршрут" — машинист: "новый маршрут — кнопка, рядом кнопка «Маршруты», уже которые
 * есть"). Поездки разложены по папкам: год, в нём месяцы. Нажатие на запись открывает её же на
 * редактирование (RouteEntryActivity). См. doc-комментарий в RouteEntry.kt про сами поля
 * записи.
 */
class RoutesActivity : AppCompatActivity() {

    private val dateFormat = MoscowTime.format("dd.MM.yyyy")
    private val excel = ExcelExchange(this) { openFolderOf(it) }

    /** Открытая папка: "" — список лет, "2026" — месяцы года, "2026-09" — поездки месяца. */
    private var folder = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_routes)
        hideSystemUi()

        folder = savedInstanceState?.getString(KEY_FOLDER) ?: ""
        findViewById<Button>(R.id.routesLoadButton).setOnClickListener { excel.startLoading() }
        findViewById<Button>(R.id.routesCloseButton).setOnClickListener { goUp() }
        onBackPressedDispatcher.addCallback(this) { goUp() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_FOLDER, folder)
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun open(folder: String) {
        this.folder = folder
        refreshList()
        findViewById<ScrollView>(R.id.routesScroll).scrollTo(0, 0)
    }

    /** Из месяца — в год, из года — к списку лет, оттуда — выход. */
    private fun goUp() = if (folder.isEmpty()) finish() else open(folder.substringBeforeLast('-', ""))

    /** После загрузки открывается самая узкая папка, в которой лежит всё загруженное. */
    private fun openFolderOf(routes: List<RouteEntry>) =
        open(routes.map { MonthSplit.mainMonth(it) }.distinct().let { months -> months.singleOrNull() ?: months.map { it.take(YEAR_LENGTH) }.distinct().singleOrNull() ?: "" })

    private fun refreshList() {
        val all = RoutesStore.loadAll(this)
        // Переходная поездка лежит в обоих месяцах.
        val byMonth = all.flatMap { route -> MonthSplit.parts(route).map { it.month to route } }.groupBy({ it.first }, { it.second }).toSortedMap()
        fun inFolder() = byMonth.filterKeys { it.startsWith(folder) }.values.flatten().distinctBy { it.id }
        // Последнюю поездку в папке могли удалить.
        while (folder.isNotEmpty() && inFolder().isEmpty()) folder = folder.substringBeforeLast('-', "")
        val routes = inFolder()

        val trips = WholeTrip.split(all)
        val container = findViewById<LinearLayout>(R.id.routesListContainer)
        container.removeAllViews()
        findViewById<TextView>(R.id.routesEmptyText).visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.routesCloseButton).text = if (folder.isEmpty()) "ЗАКРЫТЬ" else "НАЗАД"
        findViewById<TextView>(R.id.routesTitle).text = when (folder.length) {
            0 -> "Маршруты"
            YEAR_LENGTH -> "$folder год"
            else -> "${MonthSplit.title(folder)} ${folder.take(YEAR_LENGTH)}"
        }
        findViewById<Button>(R.id.routesSaveButton).apply {
            visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
            val what = when (folder.length) {
                0 -> "всё"
                YEAR_LENGTH -> "год"
                else -> "месяц"
            }
            text = "Сохранить $what в ${if (BuildConfig.OWN_TABLE) "простую таблицу" else "Excel"}"
            val name = when (folder.length) {
                0 -> "Все маршруты на ${dateFormat.format(System.currentTimeMillis())}"
                YEAR_LENGTH -> "Маршруты за $folder год"
                else -> "Маршруты, ${MonthSplit.title(folder).lowercase()} ${folder.take(YEAR_LENGTH)}"
            }
            setOnClickListener { excel.startSimple(name, routes, byMonth.keys.filter { it.startsWith(folder) }) }
        }
        when (folder.length) {
            0 -> {
                byMonth.keys.map { it.take(YEAR_LENGTH) }.distinct().forEach { year ->
                    addFolder(container, year, "$year год", byMonth.filterKeys { it.startsWith(year) }.values.flatten().distinctBy { it.id }, trips)
                }
                val deleted = RoutesStore.trash(this)
                if (deleted.isNotEmpty()) container.addView(monthButton("Корзина: ${deleted.size}", "trash") { showTrash() })
            }
            YEAR_LENGTH -> byMonth.filterKeys { it.startsWith(folder) }.forEach { (month, list) -> addFolder(container, month, MonthSplit.title(month), list, trips) }
            else -> showMonth(container, routes, all, trips)
        }
    }

    private fun showTrash() {
        val deleted = RoutesStore.trash(this)
        if (deleted.isEmpty()) return
        fun title(d: RoutesStore.Deleted) = "${dateFormat.format(d.route.dateMillis)}, ${d.route.summary()}"
        AlertDialog.Builder(this).setTitle("Корзина. Хранится ${RoutesStore.TRASH_DAYS} дней")
            .setItems(deleted.map { title(it) }.toTypedArray()) { _, which ->
                val chosen = deleted[which]
                AlertDialog.Builder(this).setMessage("${title(chosen)}\n\nУдалён ${dateFormat.format(chosen.at)}.")
                    .setPositiveButton("Вернуть") { _, _ ->
                        RoutesStore.restore(this, chosen)
                        RestAlarm.update(this)
                        openFolderOf(listOf(chosen.route))
                    }
                    .setNeutralButton("Удалить совсем") { _, _ ->
                        RoutesStore.deleteForever(this, chosen.route.id)
                        refreshList()
                    }
                    .setNegativeButton("Отмена", null).show()
            }
            .setNegativeButton("Закрыть", null).show()
    }

    private fun addFolder(container: LinearLayout, key: String, title: String, routes: List<RouteEntry>, trips: List<WholeTrip>) {
        val row = listRow("$title\n${WholeTrip.count(trips, key, routes)}").apply {
            tag = "folder $key"
            textSize = 17f
            setPadding(20, 24, 20, 24)
            setOnClickListener { open(key) }
        }
        container.addView(row)
    }

    private fun showMonth(container: LinearLayout, routes: List<RouteEntry>, all: List<RouteEntry>, trips: List<WholeTrip>) {
        container.addView(monthHeader(routes, all))
        val month = folder
        container.addView(monthButton("Сводная таблица «Итог»", "summary $month") {
            startActivity(Intent(this, RouteSummaryActivity::class.java).putExtra(RouteSummaryActivity.EXTRA_MONTH, month))
        })
        container.addView(monthButton("Отработанное время", "hours $month") { startActivity(Intent(this, RouteHoursActivity::class.java).putExtra(RouteHoursActivity.EXTRA_MONTH, month)) })
        container.addView(monthButton("Отдых", "rest $month") { startActivity(Intent(this, RouteRestActivity::class.java).putExtra(RouteRestActivity.EXTRA_MONTH, month)) })
        if (BuildConfig.OWN_TABLE) {
            container.addView(monthButton("Выгрузить месяц в мою таблицу", "excel $month") { excel.start(month, routes) })
            container.addView(monthButton("Дописать в мой файл", "append $month") { excel.startAppending(month, routes) })
        }
        val here = routes.map { it.id }.toSet()
        trips.filter { trip -> trip.legs.any { it.id in here } }.forEachIndexed { i, trip ->
            container.addView(tripTitle(trip.title(i + 1, month)))
            trip.legs.filter { it.id in here }.forEach { addRoute(container, it) }
        }
    }

    private fun addRoute(container: LinearLayout, route: RouteEntry) {
        val row = listRow(
            "${dateFormat.format(route.dateMillis)} — ${route.summary()}" + (route.workMinutes()?.let { "\nРабочее время: ${WorkTime.format(it)}" } ?: "") +
                (MonthSplit.label(route)?.let { "\nПереходная: $it" } ?: "")
        )
        row.setOnClickListener {
            startActivity(Intent(this, RouteEntryActivity::class.java).putExtra(RouteEntryActivity.EXTRA_ROUTE_ID, route.id))
        }
        container.addView(row)
    }

    private fun tripTitle(title: String) = TextView(this).apply {
        text = title
        setTextColor(getColor(R.color.accent))
        textSize = 15f
        setTypeface(null, android.graphics.Typeface.BOLD)
        setPadding(12, 24, 12, 10)
    }

    private fun listRow(content: String) = TextView(this).apply {
        text = content
        setTextColor(getColor(R.color.text_main))
        typeface = android.graphics.Typeface.MONOSPACE
        textSize = 15f
        setPadding(12, 14, 12, 14)
        setBackgroundResource(R.drawable.bg_header_toggle)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
    }

    private fun monthButton(title: String, key: String, action: () -> Unit): Button =
        Button(android.view.ContextThemeWrapper(this, R.style.HeaderToggleButton), null, 0, R.style.HeaderToggleButton).apply {
            text = title
            tag = key
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
            setOnClickListener { action() }
        }

    /** Итог за месяц. Поездки без явки или сдачи в сумму не попадают — их число показано
     *  отдельно, чтобы неполный итог не выглядел полным. */
    private fun monthHeader(routes: List<RouteEntry>, all: List<RouteEntry>): TextView {
        val lines = TripReport.month(folder, routes, EnergyNormTable.load(this), MonthHoursStore.load(this, folder), all)
        return TextView(this).apply {
            text = lines.joinToString("\n")
            setTextColor(getColor(R.color.accent))
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 14f
            setPadding(12, 24, 12, 14)
        }
    }

    private companion object {
        const val KEY_FOLDER = "folder"
        const val YEAR_LENGTH = 4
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
