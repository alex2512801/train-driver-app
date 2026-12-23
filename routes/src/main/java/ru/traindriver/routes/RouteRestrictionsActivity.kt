package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.SpeedRestriction
import ru.traindriver.routes.route.StationAssetLoader

/** Вкладка "Ограничения скорости". Каждое ограничение прибавляет к норме электроэнергии. */
class RouteRestrictionsActivity : KeypadEntryActivity() {

    private class Row(val place: AutoCompleteTextView, val speed: ChoiceButton)

    private val rows = mutableListOf<Row>()
    private lateinit var draft: RouteEntry
    private lateinit var stationAdapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_restrictions)
        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        val stations = StationAssetLoader.loadStations(this) + StationAssetLoader.loadStations(this, "track_stations_borzya.json")
        stationAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, stations.map { it.name }.distinct().sorted())
        draft.speedRestrictions.forEach { addRow(it) }
        bindKeypad(emptyList())

        findViewById<Button>(R.id.rrAddButton).setOnClickListener { addRow(SpeedRestriction()).place.requestFocus() }
        findViewById<Button>(R.id.rrDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(speedRestrictions = rows.map { SpeedRestriction(it.place.text.toString().trim(), it.speed.value) }
                .filter { it.place.isNotEmpty() || it.speed.isNotEmpty() })
        }
    }

    private fun addRow(saved: SpeedRestriction): Row {
        val container = findViewById<LinearLayout>(R.id.rrContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_restriction, container, false)
        container.addView(root)
        val station = root.findViewById<TextView>(R.id.restrictionStation)
        val place = root.findViewById<AutoCompleteTextView>(R.id.restrictionPlace).apply {
            setAdapter(stationAdapter)
            setText(saved.place)
            doAfterTextChanged { showStation(station, it.toString()) }
        }
        showStation(station, saved.place)
        val row = Row(place, ChoiceButton(root.findViewById(R.id.restrictionSpeedButton), ChoiceList.SPEEDS, saved.speed, hint = "Скор."))
        root.findViewById<Button>(R.id.restrictionRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
        }
        rows.add(row)
        return row
    }

    /** Для километра — за какой он станцией по ходу поезда. */
    private fun showStation(view: TextView, place: String) {
        val km = place.trim().toIntOrNull()
        val even = draft.isEven()
        val name = if (km != null && even != null) LineStations.stationBehind(km, even, draft.lineBranch()) else null
        view.text = name?.let { "за станцией $it" }
        view.visibility = if (name == null) View.GONE else View.VISIBLE
    }
}
