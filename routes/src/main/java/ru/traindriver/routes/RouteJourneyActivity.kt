package ru.traindriver.routes

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.Stop
import ru.traindriver.routes.route.StationAssetLoader

/**
 * Вкладка "В пути следования" — см. doc-комментарий в activity_route_journey.xml и в
 * RouteEntry.kt. Только список остановок (их число меняется, поэтому клавиатура
 * переподключается заново через [rebindKeypad] при каждом добавлении/удалении строки) — сам
 * маршрут и завершение поездки машинист попросил перенести на вкладку "Приёмка".
 */
class RouteJourneyActivity : KeypadEntryActivity() {

    private data class TimeField(val hour: EditText, val minute: EditText)
    private data class StopRow(
        val root: View,
        val place: AutoCompleteTextView,
        val arrival: TimeField,
        val departure: TimeField,
        val idleText: TextView,
        val warning: EditText,
        val maneuverStart: TimeField,
        val maneuverEnd: TimeField,
        var sideTrack: Boolean
    )

    private val stopRows = mutableListOf<StopRow>()
    private lateinit var stationAdapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_journey)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        val allStations = StationAssetLoader.loadStations(this) +
            StationAssetLoader.loadStations(this, "track_stations_borzya.json")
        val stationNames = allStations.map { it.name }.distinct().sorted()
        stationAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, stationNames)

        for (stop in draft.stops) addStopRow(stop)

        findViewById<Button>(R.id.rjAddStopButton).setOnClickListener {
            addStopRow(Stop())
            rebindKeypad()
        }

        rebindKeypad()

        findViewById<Button>(R.id.rjDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                stops = stopRows.map { row ->
                    Stop(
                        place = row.place.text.toString(),
                        arrival = timeString(row.arrival),
                        departure = timeString(row.departure),
                        warning = row.warning.text.toString(),
                        maneuverStart = timeString(row.maneuverStart),
                        maneuverEnd = timeString(row.maneuverEnd),
                        sideTrack = row.sideTrack
                    )
                }
            )
        }
    }

    private fun addStopRow(saved: Stop) {
        val container = findViewById<LinearLayout>(R.id.rjStopsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_stop, container, false)
        container.addView(root)
        val place = root.findViewById<AutoCompleteTextView>(R.id.stopPlace).apply {
            setAdapter(stationAdapter)
            setText(saved.place)
        }
        val arrival = TimeField(root.findViewById(R.id.stopArrivalHour), root.findViewById(R.id.stopArrivalMinute))
        val departure = TimeField(root.findViewById(R.id.stopDepartureHour), root.findViewById(R.id.stopDepartureMinute))
        val idleText = root.findViewById<TextView>(R.id.stopIdleText)
        val warning = root.findViewById<EditText>(R.id.stopWarning).apply { setText(saved.warning) }
        val maneuverStart = TimeField(root.findViewById(R.id.stopManeuverStartHour), root.findViewById(R.id.stopManeuverStartMinute))
        val maneuverEnd = TimeField(root.findViewById(R.id.stopManeuverEndHour), root.findViewById(R.id.stopManeuverEndMinute))
        setTime(arrival, saved.arrival)
        setTime(departure, saved.departure)
        setTime(maneuverStart, saved.maneuverStart)
        setTime(maneuverEnd, saved.maneuverEnd)
        val row = StopRow(root, place, arrival, departure, idleText, warning, maneuverStart, maneuverEnd, saved.sideTrack)
        val sideButton = root.findViewById<Button>(R.id.stopSideTrackButton)
        fun refreshSide() {
            sideButton.text = if (row.sideTrack) "Боковой: да" else "Боковой: нет"
        }
        sideButton.setOnClickListener {
            row.sideTrack = !row.sideTrack
            refreshSide()
        }
        refreshSide()
        val idleWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateIdleText(row)
        }
        arrival.hour.addTextChangedListener(idleWatcher)
        arrival.minute.addTextChangedListener(idleWatcher)
        departure.hour.addTextChangedListener(idleWatcher)
        departure.minute.addTextChangedListener(idleWatcher)
        updateIdleText(row)
        root.findViewById<Button>(R.id.stopRemoveButton).setOnClickListener {
            container.removeView(root)
            stopRows.remove(row)
            rebindKeypad()
        }
        stopRows.add(row)
    }

    /** Простой считается сам — отправление минус прибытие. */
    private fun updateIdleText(row: StopRow) {
        val arrivalMin = timeString(row.arrival).toMinutesOrNull()
        val departureMin = timeString(row.departure).toMinutesOrNull()
        row.idleText.text = if (arrivalMin != null && departureMin != null) {
            val diff = ((departureMin - arrivalMin) + 24 * 60) % (24 * 60)
            "Простой: %d:%02d".format(diff / 60, diff % 60)
        } else {
            "Простой: —"
        }
    }

    private fun String.toMinutesOrNull(): Int? {
        if (isBlank()) return null
        val parts = split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun rebindKeypad() {
        val specs = mutableListOf<InputSpec>()
        for (row in stopRows) {
            specs.add(InputSpec(row.arrival.hour, 2, 23))
            specs.add(InputSpec(row.arrival.minute, 2, 59))
            specs.add(InputSpec(row.departure.hour, 2, 23))
            specs.add(InputSpec(row.departure.minute, 2, 59))
            specs.add(InputSpec(row.maneuverStart.hour, 2, 23))
            specs.add(InputSpec(row.maneuverStart.minute, 2, 59))
            specs.add(InputSpec(row.maneuverEnd.hour, 2, 23))
            specs.add(InputSpec(row.maneuverEnd.minute, 2, 59))
        }
        bindKeypad(specs)
    }

    private fun setTime(field: TimeField, saved: String) {
        val parts = saved.split(":")
        field.hour.setText(parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "")
        field.minute.setText(parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "")
    }

    private fun timeString(field: TimeField): String {
        val h = field.hour.text.toString()
        val m = field.minute.text.toString()
        if (h.isBlank() && m.isBlank()) return ""
        val hh = (h.toIntOrNull() ?: 0).coerceIn(0, 23)
        val mm = (m.toIntOrNull() ?: 0).coerceIn(0, 59)
        return "%02d:%02d".format(hh, mm)
    }
}
