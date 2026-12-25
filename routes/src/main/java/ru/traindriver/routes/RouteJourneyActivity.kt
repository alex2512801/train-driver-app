package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.Stop
import ru.traindriver.routes.route.WorkTime

/**
 * Раздел 4 "Информация о следовании" — см. doc-комментарий в activity_route_journey.xml и в
 * RouteEntry.kt. Только список остановок (их число меняется, поэтому клавиатура
 * переподключается заново через [rebindKeypad] при каждом добавлении/удалении строки) — сам
 * маршрут и завершение поездки машинист попросил перенести на вкладку "Приёмка".
 */
class RouteJourneyActivity : KeypadEntryActivity() {

    private data class StopRow(
        val root: View,
        val place: AutoCompleteTextView,
        val arrival: TimeField,
        val departure: TimeField,
        val idleText: TextView,
        val stationText: TextView,
        val note: EditText,
        val warning: EditText,
        val offRoute: View,
        val offRouteArrival: TimeField,
        val offRouteDeparture: TimeField,
        var sideTrack: Boolean
    ) {
        fun stop() = Stop(
            place = place.text.toString().trim(), arrival = arrival.value, departure = departure.value,
            warning = warning.text.toString(),
            sideTrack = sideTrack, note = note.text.toString().trim(),
            offRouteArrival = offRouteArrival.value, offRouteDeparture = offRouteDeparture.value
        )
    }

    private val stopRows = mutableListOf<StopRow>()
    private lateinit var stationAdapter: ArrayAdapter<String>
    private lateinit var draft: RouteEntry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_journey)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        stationAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, LineStations.NAMES)

        for (stop in draft.stops) addStopRow(stop)

        findViewById<Button>(R.id.rjAddStopButton).setOnClickListener {
            addStopRow(Stop())
            rebindKeypad()
        }

        rebindKeypad()

        findViewById<Button>(R.id.rjDoneButton).setOnClickListener { finish() }
        refreshStations()
        autosave { current -> current.copy(stops = stopRows.map { it.stop() }) }
    }

    private fun addStopRow(saved: Stop) {
        val container = findViewById<LinearLayout>(R.id.rjStopsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_stop, container, false)
        container.addView(root)
        val place = root.findViewById<AutoCompleteTextView>(R.id.stopPlace).apply {
            setAdapter(stationAdapter)
            setText(saved.place)
        }
        val arrival = TimeField(root, R.id.stopArrivalHour, R.id.stopArrivalMinute).apply { value = saved.arrival }
        val departure = TimeField(root, R.id.stopDepartureHour, R.id.stopDepartureMinute).apply { value = saved.departure }
        val idleText = root.findViewById<TextView>(R.id.stopIdleText)
        val warning = root.findViewById<EditText>(R.id.stopWarning).apply { setText(saved.warning) }
        val note = root.findViewById<EditText>(R.id.stopNote).apply { setText(saved.note) }
        val row = StopRow(
            root, place, arrival, departure, idleText, root.findViewById(R.id.stopStationText), note, warning,
            root.findViewById(R.id.stopOffRouteRow),
            TimeField(root, R.id.stopOffArrivalHour, R.id.stopOffArrivalMinute).apply { value = saved.offRouteArrival },
            TimeField(root, R.id.stopOffDepartureHour, R.id.stopOffDepartureMinute).apply { value = saved.offRouteDeparture },
            saved.sideTrack
        )
        val offRouteButton = root.findViewById<Button>(R.id.stopOffRouteButton)
        fun showOffRoute(show: Boolean) {
            row.offRoute.visibility = if (show) View.VISIBLE else View.GONE
            offRouteButton.visibility = if (show) View.GONE else View.VISIBLE
        }
        showOffRoute(saved.offRouteArrival.isNotBlank() || saved.offRouteDeparture.isNotBlank())
        offRouteButton.setOnClickListener {
            showOffRoute(true)
            rebindKeypad()
        }
        place.doAfterTextChanged { refreshStations() }
        root.findViewById<Button>(R.id.stopStationButton).setOnClickListener {
            root.rootView.findFocus()?.clearFocus()
            StationPicker.show(this, "Станция", allowEntrySignal = true) { name ->
                place.setText(name)
                place.dismissDropDown()
            }
        }
        for ((id, words) in listOf(R.id.stopTrackButton to "путь", R.id.stopWrongTrackButton to "непр. путь")) {
            root.findViewById<Button>(id).setOnClickListener {
                note.setText("${note.text.trim()} $words ".trimStart())
                note.requestFocus()
                note.setSelection(note.text.length)
            }
        }
        val sideButton = root.findViewById<Button>(R.id.stopSideTrackButton)
        fun refreshSide() {
            sideButton.text = if (row.sideTrack) "Боковой: да" else "Боковой: нет"
        }
        sideButton.setOnClickListener {
            row.sideTrack = !row.sideTrack
            refreshSide()
        }
        refreshSide()
        for (field in listOf(arrival.hour, arrival.minute, departure.hour, departure.minute)) {
            field.doAfterTextChanged { updateIdleText(row) }
        }
        updateIdleText(row)
        root.findViewById<Button>(R.id.stopRemoveButton).setOnClickListener {
            container.removeView(root)
            stopRows.remove(row)
            rebindKeypad()
            refreshStations()
        }
        stopRows.add(row)
    }

    /** Простой считается сам — отправление минус прибытие. */
    private fun updateIdleText(row: StopRow) {
        row.idleText.text = "Простой: ${row.stop().idleMinutes()?.let { WorkTime.formatIdle(it) } ?: "—"}"
    }

    /** Километр и стоянка у входного относятся к станции, которую проехали перед ними. */
    private fun refreshStations() {
        val trip = draft.copy(stops = stopRows.map { it.stop() })
        for (row in stopRows) {
            val text = stationNote(row.stop().place, trip)
            row.stationText.text = text
            row.stationText.visibility = if (text == null) View.GONE else View.VISIBLE
        }
    }

    private fun stationNote(place: String, trip: RouteEntry): String? {
        val km = place.toIntOrNull()
        val finished = km != null && place.length == KM_DIGITS
        if (!finished && !LineStations.isEntrySignal(place)) return null
        val even = trip.isEven() ?: return "К станции: укажите откуда и куда в разделе 1"
        LineStations.previousStation(place, even, trip.lineBranch())?.let { return "К станции: $it" }
        return if (km != null && km > LineStations.KM_KARYMSKAYA && trip.lineBranch() == null) "К станции: выберите восток или юг в разделе 1" else null
    }

    private fun rebindKeypad() {
        val specs = stopRows.flatMap { row ->
            row.arrival.specs() + row.departure.specs() +
                if (row.offRoute.visibility == View.VISIBLE) row.offRouteArrival.specs() + row.offRouteDeparture.specs() else emptyList()
        }
        bindKeypad(specs)
    }

    private companion object {
        const val KM_DIGITS = 4
    }
}
