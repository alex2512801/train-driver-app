package ru.traindriver.routes

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.TripReport

/** Вкладка "Расчёт": всё, что маршрутный лист считает по введённым данным поездки. */
class RouteCalcActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_calc)
        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        findViewById<TextView>(R.id.rcText).text = TripReport.trip(draft, EnergyNormTable.load(this)).joinToString("\n")
        findViewById<Button>(R.id.rcDoneButton).setOnClickListener { finish() }
    }
}
