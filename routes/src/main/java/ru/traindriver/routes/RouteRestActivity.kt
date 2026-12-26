package ru.traindriver.routes

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EmmReport
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MonthSummary
import ru.traindriver.routes.route.RestReport
import ru.traindriver.routes.route.RouteEntry

/** Раздел 16 "Отдых": в пункте оборота и дома, по этой поездке и по всем за месяц. */
class RouteRestActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_MONTH = MonthScreen.EXTRA_MONTH
    }

    private var trip: RouteEntry? = null
    private lateinit var month: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_rest)
        trip = MonthScreen.trip(this, intent)
        month = savedInstanceState?.getString(EXTRA_MONTH) ?: intent.getStringExtra(EXTRA_MONTH) ?: trip?.let { MonthSplit.mainMonth(it) } ?: run { finish(); return }
        findViewById<TextView>(R.id.msHeaderText).text = if (trip == null) "Отдых" else "16. Отдых"
        MonthScreen.bind(this, { month }) { show(it) }
        show(month)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::month.isInitialized) outState.putString(EXTRA_MONTH, month)
    }

    private fun show(month: String) {
        this.month = month
        val summary = MonthSummary(MonthScreen.routes(this, trip), month, EnergyNormTable.load(this))
        val container = findViewById<LinearLayout>(R.id.msContainer)
        container.removeAllViews()
        trip?.let { summary.leg(it.id) }?.let { container.addSection(EmmReport.Section("ПОСЛЕ ЭТОЙ ПОЕЗДКИ", listOf(RestReport.card(it))), WIDE) }
        val others = summary.legs.filter { it.endsHere && it.route.id != trip?.id }.reversed()
        if (others.isNotEmpty()) container.addSection(EmmReport.Section(if (trip == null) "ПОЕЗДКИ МЕСЯЦА" else "ДРУГИЕ ПОЕЗДКИ МЕСЯЦА", others.map { RestReport.card(it) }), WIDE)
        if (container.childCount == 0) container.addView(label("В этом месяце поездок нет", R.color.text_label, 16f))
        container.addView(label(NOTE, R.color.text_label, 13f), margins(top = 10))
    }
}

private const val WIDE = 2f

private const val NOTE = "Время московское. Считается, как в вашей таблице. В обороте: 50 % — половина отработанного (после работы меньше 6 часов — 3 часа), " +
    "100 % — столько же, сколько отработано. Дома: отработано за поездку × 2,61 минус отдых в обороте, не меньше 16 часов; с выходным — на сутки больше, не меньше 48 часов. " +
    "Минимальный: не меньше 16 часов, а если в поездке две ночи и больше — ещё и до конца следующей ночи, которую спят дома, до 23:00. Ночь — с 18:00 до 23:00 по Москве: сдача в 18:00 — уже ночь, явка в 23:00 — ещё нет."
