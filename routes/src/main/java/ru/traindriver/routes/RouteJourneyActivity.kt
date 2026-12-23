package ru.traindriver.routes

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.Stop
import ru.traindriver.routes.route.StationAssetLoader

/**
 * Вкладка "В пути следования" — см. doc-комментарий в activity_route_journey.xml и в
 * RouteEntry.kt. Маршрут (откуда-куда, направление считается само) + список остановок (их
 * число меняется, поэтому клавиатура переподключается заново через [rebindKeypad] при каждом
 * добавлении/удалении строки) + хвост поездки (заход КП, сдача электровоза, сдача
 * окончательная).
 */
class RouteJourneyActivity : KeypadEntryActivity() {

    private data class TimeField(val hour: EditText, val minute: EditText)
    private data class StopRow(
        val root: View,
        val place: EditText,
        val arrival: TimeField,
        val departure: TimeField,
        val idleText: TextView,
        val warning: EditText,
        val maneuverStart: TimeField,
        val maneuverEnd: TimeField
    )

    private var byStations = true
    private var stationChainageM: Map<String, Double> = emptyMap()
    private val stopRows = mutableListOf<StopRow>()

    private lateinit var fromStationSpinner: Spinner
    private lateinit var toStationSpinner: Spinner
    private lateinit var fromKmInput: EditText
    private lateinit var toKmInput: EditText
    private lateinit var kpZahod: TimeField
    private lateinit var sdachaStart: TimeField
    private lateinit var sdachaEnd: TimeField
    private lateinit var sdachaFinal: TimeField

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_journey)

        val draft = RouteDraftStore.draft ?: run { finish(); return }
        byStations = draft.byStations

        fromStationSpinner = findViewById(R.id.rjFromStationSpinner)
        toStationSpinner = findViewById(R.id.rjToStationSpinner)
        fromKmInput = findViewById(R.id.rjFromKmInput)
        toKmInput = findViewById(R.id.rjToKmInput)

        val allStations = StationAssetLoader.loadStations(this) +
            StationAssetLoader.loadStations(this, "track_stations_borzya.json")
        stationChainageM = allStations.groupBy { it.name }.mapValues { (_, list) -> list.first().chainageM }
        val stationNames = allStations.map { it.name }.distinct().sorted()
        val stationAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, stationNames)
        fromStationSpinner.adapter = stationAdapter
        toStationSpinner.adapter = stationAdapter
        if (draft.fromStation.isNotBlank()) fromStationSpinner.setSelection(stationNames.indexOf(draft.fromStation).coerceAtLeast(0))
        if (draft.toStation.isNotBlank()) toStationSpinner.setSelection(stationNames.indexOf(draft.toStation).coerceAtLeast(0))
        fromKmInput.setText(draft.fromKm)
        toKmInput.setText(draft.toKm)

        kpZahod = inflateTimeRow(R.id.rjKpZahodRow, "Заход КП (в депо)")
        sdachaStart = inflateTimeRow(R.id.rjSdachaStartRow, "Начало сдачи эл-за")
        sdachaEnd = inflateTimeRow(R.id.rjSdachaEndRow, "Окончание сдачи эл-за")
        sdachaFinal = inflateTimeRow(R.id.rjSdachaFinalRow, "Сдача (окончательная)")
        setTime(kpZahod, draft.kpZahod)
        setTime(sdachaStart, draft.sdachaStart)
        setTime(sdachaEnd, draft.sdachaEnd)
        setTime(sdachaFinal, draft.sdachaFinal)

        for (stop in draft.stops) addStopRow(stop)

        val kmWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = recomputeDirection()
        }
        fromKmInput.addTextChangedListener(kmWatcher)
        toKmInput.addTextChangedListener(kmWatcher)
        val stationSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = recomputeDirection()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        fromStationSpinner.onItemSelectedListener = stationSelectedListener
        toStationSpinner.onItemSelectedListener = stationSelectedListener

        findViewById<Button>(R.id.rjRouteTypeToggle).setOnClickListener {
            byStations = !byStations
            refreshRouteTypeUi()
            recomputeDirection()
        }
        findViewById<Button>(R.id.rjAddStopButton).setOnClickListener {
            addStopRow(Stop())
            rebindKeypad()
        }

        refreshRouteTypeUi()
        recomputeDirection()
        rebindKeypad()

        findViewById<Button>(R.id.rjDoneButton).setOnClickListener {
            RouteDraftStore.draft = draft.copy(
                byStations = byStations,
                fromStation = (fromStationSpinner.selectedItem as? String) ?: "",
                toStation = (toStationSpinner.selectedItem as? String) ?: "",
                fromKm = fromKmInput.text.toString(),
                toKm = toKmInput.text.toString(),
                direction = currentDirection(),
                stops = stopRows.map { row ->
                    Stop(
                        place = row.place.text.toString(),
                        arrival = timeString(row.arrival),
                        departure = timeString(row.departure),
                        warning = row.warning.text.toString(),
                        maneuverStart = timeString(row.maneuverStart),
                        maneuverEnd = timeString(row.maneuverEnd)
                    )
                },
                kpZahod = timeString(kpZahod),
                sdachaStart = timeString(sdachaStart),
                sdachaEnd = timeString(sdachaEnd),
                sdachaFinal = timeString(sdachaFinal)
            )
            finish()
        }
    }

    private fun refreshRouteTypeUi() {
        findViewById<Button>(R.id.rjRouteTypeToggle).text = if (byStations) "По станциям" else "По километрам"
        findViewById<LinearLayout>(R.id.rjStationsBlock).visibility = if (byStations) View.VISIBLE else View.GONE
        findViewById<LinearLayout>(R.id.rjKmBlock).visibility = if (byStations) View.GONE else View.VISIBLE
    }

    private fun currentDirection(): Direction {
        val (fromPos, toPos) = if (byStations) {
            val from = fromStationSpinner.selectedItem as? String
            val to = toStationSpinner.selectedItem as? String
            (from?.let { stationChainageM[it] }) to (to?.let { stationChainageM[it] })
        } else {
            fromKmInput.text.toString().toDoubleOrNull() to toKmInput.text.toString().toDoubleOrNull()
        }
        return if (fromPos != null && toPos != null && toPos < fromPos) Direction.ODD else Direction.EVEN
    }

    /** Машинист: "чётно это уже само определяется" — см. doc-комментарий в RouteEntry.kt. */
    private fun recomputeDirection() {
        val d = currentDirection()
        findViewById<TextView>(R.id.rjDirectionText).text =
            "Направление: ${if (d == Direction.EVEN) "чётное" else "нечётное"}"
    }

    private fun addStopRow(saved: Stop) {
        val container = findViewById<LinearLayout>(R.id.rjStopsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_stop, container, false)
        container.addView(root)
        val place = root.findViewById<EditText>(R.id.stopPlace).apply { setText(saved.place) }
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
        val row = StopRow(root, place, arrival, departure, idleText, warning, maneuverStart, maneuverEnd)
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

    /** Простой считается сам — отправление минус прибытие (машинист подтвердил структуру "В
     *  пути следования" как есть, попросив только добавить отображение простоя). */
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
        val specs = mutableListOf(
            InputSpec(kpZahod.hour, 2), InputSpec(kpZahod.minute, 2),
            InputSpec(sdachaStart.hour, 2), InputSpec(sdachaStart.minute, 2),
            InputSpec(sdachaEnd.hour, 2), InputSpec(sdachaEnd.minute, 2),
            InputSpec(sdachaFinal.hour, 2), InputSpec(sdachaFinal.minute, 2),
            InputSpec(fromKmInput, 4) { !byStations }, InputSpec(toKmInput, 4) { !byStations }
        )
        for (row in stopRows) {
            specs.add(InputSpec(row.arrival.hour, 2))
            specs.add(InputSpec(row.arrival.minute, 2))
            specs.add(InputSpec(row.departure.hour, 2))
            specs.add(InputSpec(row.departure.minute, 2))
            specs.add(InputSpec(row.maneuverStart.hour, 2))
            specs.add(InputSpec(row.maneuverStart.minute, 2))
            specs.add(InputSpec(row.maneuverEnd.hour, 2))
            specs.add(InputSpec(row.maneuverEnd.minute, 2))
        }
        bindKeypad(specs)
    }

    private fun inflateTimeRow(containerId: Int, label: String): TimeField {
        val container = findViewById<LinearLayout>(containerId)
        val row = LayoutInflater.from(this).inflate(R.layout.row_time_field, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.timeFieldLabel).text = label
        return TimeField(row.findViewById(R.id.timeFieldHour), row.findViewById(R.id.timeFieldMinute))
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
