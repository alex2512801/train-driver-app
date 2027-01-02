package ru.traindriver.routes

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EmmReport
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MonthSummary
import ru.traindriver.routes.route.RestReport
import ru.traindriver.routes.route.RouteEntry

/** Раздел 16 "Отдых": только после той поездки, из которой его открыли, — в пункте оборота или дома.
 *  Из папки месяца — по всем поездкам месяца. */
class RouteRestActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_MONTH = MonthScreen.EXTRA_MONTH
    }

    private var month: String? = null
    private var refreshAlarm: () -> Unit = {}
    private var askedNotifications = false
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshAlarm() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_rest)
        val trip = MonthScreen.trip(this, intent)
        if (trip != null) {
            findViewById<TextView>(R.id.msHeaderText).text = "17. Отдых"
            findViewById<View>(R.id.msMonthRow).visibility = View.GONE
            findViewById<View>(R.id.msDoneButton).setOnClickListener { finish() }
            showTrip(trip)
            return
        }
        val first = savedInstanceState?.getString(EXTRA_MONTH) ?: intent.getStringExtra(EXTRA_MONTH) ?: run { finish(); return }
        findViewById<TextView>(R.id.msHeaderText).text = "Отдых"
        month = first
        MonthScreen.bind(this, { month!! }) { showMonth(it) }
        showMonth(first)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        month?.let { outState.putString(EXTRA_MONTH, it) }
    }

    private fun showTrip(trip: RouteEntry) {
        val leg = MonthSummary(MonthScreen.routes(this, trip), MonthSplit.mainMonth(trip), EnergyNormTable.load(this)).leg(trip.id) ?: return
        val container = findViewById<LinearLayout>(R.id.msContainer)
        container.addSection(EmmReport.Section("ПОСЛЕ ЭТОЙ ПОЕЗДКИ", listOf(RestReport.card(leg))), WIDE)
        if (!leg.endsAtHome) showAlarm(container)
        container.addView(label("Время московское. " + if (leg.endsAtHome) HOME_NOTE else TURNAROUND_NOTE, R.color.text_label, 13f), margins(top = 10))
    }

    private fun showAlarm(container: LinearLayout) {
        val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(block, margins(top = 10))
        fun button(title: String, action: () -> Unit) = Button(ContextThemeWrapper(this, R.style.HeaderToggleButton), null, 0, R.style.HeaderToggleButton).apply {
            text = title
            setOnClickListener { action() }
        }
        refreshAlarm = {
            block.removeAllViews()
            val on = RestAlarm.isOn(this) == true
            block.addView(button("Сигнал за ${RestReport.SIGNAL_BEFORE} минут до 100 %: ${if (on) "да" else "нет"}") {
                RestAlarm.set(this, !on)
                refreshAlarm()
                if (!on && !RestAlarm.canNotify(this)) allowNotifications()
            }.apply { tag = "alarm" })
            if (on && !RestAlarm.canNotify(this)) {
                block.addView(label("Телефон не покажет сигнал: уведомления этой программе запрещены.", R.color.bad, 14f), margins(top = 6, bottom = 6))
                block.addView(button("Разрешить уведомления") { allowNotifications() })
            } else if (on) RestAlarm.next(this)?.let { block.addView(label("Сигнал будет ${MonthSummary.dayAndTime(it.at)} по Москве.", R.color.text_label, 14f), margins(top = 6)) }
        }
        refreshAlarm()
    }

    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotifications) {
            askedNotifications = true
            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    override fun onResume() {
        super.onResume()
        refreshAlarm()
    }

    private fun showMonth(month: String) {
        this.month = month
        val summary = MonthSummary(MonthScreen.routes(this, null), month, EnergyNormTable.load(this))
        val container = findViewById<LinearLayout>(R.id.msContainer)
        container.removeAllViews()
        val legs = summary.legs.filter { it.endsHere }
        if (legs.isEmpty()) container.addView(label("В этом месяце поездок нет", R.color.text_label, 16f))
        else container.addSection(EmmReport.Section("ПОЕЗДКИ МЕСЯЦА", legs.map { RestReport.card(it) }), WIDE)
        container.addView(label("Время московское. В обороте: $TURNAROUND_NOTE Дома: $HOME_NOTE", R.color.text_label, 13f), margins(top = 10))
    }
}

private const val WIDE = 2f

private const val TURNAROUND_NOTE = "50 % — половина отработанного (после работы меньше 6 часов — 3 часа), 100 % — столько же, сколько отработано."

private const val HOME_NOTE = "Отработано за всю поездку от выезда из дома × 2,61 минус отдых в обороте, не меньше 16 часов; с выходным — на сутки больше, не меньше 48 часов. " +
    "Минимальный: не меньше 16 часов, а если в поездке две ночи и больше — ещё и до конца следующей ночи, которую спят дома, до 23:00. Ночь — с 18:00 до 23:00: сдача в 18:00 — уже ночь, явка в 23:00 — ещё нет."
