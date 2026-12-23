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
import android.widget.Spinner
import android.widget.TextView
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.StationAssetLoader

/**
 * Вкладка "Приёмка" — см. doc-комментарий в activity_route_priemka.xml и в RouteEntry.kt.
 * Читает/дописывает RouteDraftStore.draft (черновик живёт, пока открыт "Новый маршрут" —
 * записывается в RoutesStore только кнопкой "Сохранить" на хабе, RouteEntryActivity).
 *
 * Машинист попросил перенести сюда из "В пути следования": сам маршрут (откуда-куда,
 * направление считается само) и завершение поездки (заход КП, сдача эл-за) — "приёмка"
 * покрывает весь цикл "принял — сдал" локомотива.
 */
class RoutePriemkaActivity : KeypadEntryActivity() {

    private data class TimeField(val hour: EditText, val minute: EditText)

    private var byStations = true
    private var stationChainageM: Map<String, Double> = emptyMap()
    private lateinit var fromStationInput: AutoCompleteTextView
    private lateinit var toStationInput: AutoCompleteTextView
    private lateinit var fromKmInput: EditText
    private lateinit var toKmInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_priemka)

        val draft = RouteDraftStore.draft ?: run { finish(); return }

        val yavka = inflateTimeRow(R.id.rpYavkaRow, "Явка")
        val priemkaStart = inflateTimeRow(R.id.rpPriemkaStartRow, "Начало приёмки эл-за")
        val priemkaEnd = inflateTimeRow(R.id.rpPriemkaEndRow, "Окончание приёмки эл-за")
        val kpVyhod = inflateTimeRow(R.id.rpKpVyhodRow, "Выход КП")
        val kpZahod = inflateTimeRow(R.id.rpKpZahodRow, "Заход КП (в депо)")
        val sdachaStart = inflateTimeRow(R.id.rpSdachaStartRow, "Начало сдачи эл-за")
        val sdachaEnd = inflateTimeRow(R.id.rpSdachaEndRow, "Окончание сдачи эл-за")
        val sdachaFinal = inflateTimeRow(R.id.rpSdachaFinalRow, "Сдача (окончательная)")

        val locoNumberInput = findViewById<EditText>(R.id.rpLocoNumberInput)
        val bruttoInput = findViewById<EditText>(R.id.rpBruttoInput)
        val nettoInput = findViewById<EditText>(R.id.rpNettoInput)
        val axlesInput = findViewById<EditText>(R.id.rpAxlesInput)
        val condLengthInput = findViewById<EditText>(R.id.rpCondLengthInput)
        val seriesSpinner = findViewById<Spinner>(R.id.rpSeriesSpinner)

        val seriesNames = LocomotiveTable.SERIES
        seriesSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, seriesNames)

        setTime(yavka, draft.yavka)
        setTime(priemkaStart, draft.priemkaStart)
        setTime(priemkaEnd, draft.priemkaEnd)
        setTime(kpVyhod, draft.kpVyhod)
        setTime(kpZahod, draft.kpZahod)
        setTime(sdachaStart, draft.sdachaStart)
        setTime(sdachaEnd, draft.sdachaEnd)
        setTime(sdachaFinal, draft.sdachaFinal)
        locoNumberInput.setText(draft.locoNumber)
        bruttoInput.setText(draft.bruttoT)
        nettoInput.setText(draft.nettoT)
        axlesInput.setText(draft.axles)
        condLengthInput.setText(draft.condLength)
        if (draft.locoSeries.isNotBlank()) {
            seriesSpinner.setSelection(seriesNames.indexOf(draft.locoSeries).coerceAtLeast(0))
        }

        // Маршрут — машинист: "чётно это уже само определяется", считается из откуда/куда.
        byStations = draft.byStations
        fromStationInput = findViewById(R.id.rpFromStationInput)
        toStationInput = findViewById(R.id.rpToStationInput)
        fromKmInput = findViewById(R.id.rpFromKmInput)
        toKmInput = findViewById(R.id.rpToKmInput)

        val allStations = StationAssetLoader.loadStations(this) +
            StationAssetLoader.loadStations(this, "track_stations_borzya.json")
        stationChainageM = allStations.groupBy { it.name }.mapValues { (_, list) -> list.first().chainageM }
        val stationNames = allStations.map { it.name }.distinct().sorted()
        val stationAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, stationNames)
        fromStationInput.setAdapter(stationAdapter)
        toStationInput.setAdapter(stationAdapter)
        fromStationInput.setText(draft.fromStation)
        toStationInput.setText(draft.toStation)
        fromKmInput.setText(draft.fromKm)
        toKmInput.setText(draft.toKm)

        val routeWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = recomputeDirection()
        }
        fromStationInput.addTextChangedListener(routeWatcher)
        toStationInput.addTextChangedListener(routeWatcher)
        fromKmInput.addTextChangedListener(routeWatcher)
        toKmInput.addTextChangedListener(routeWatcher)

        findViewById<Button>(R.id.rpRouteTypeToggle).setOnClickListener {
            byStations = !byStations
            refreshRouteTypeUi()
            recomputeDirection()
        }
        refreshRouteTypeUi()
        recomputeDirection()

        bindKeypad(listOf(
            InputSpec(yavka.hour, 2), InputSpec(yavka.minute, 2),
            InputSpec(priemkaStart.hour, 2), InputSpec(priemkaStart.minute, 2),
            InputSpec(priemkaEnd.hour, 2), InputSpec(priemkaEnd.minute, 2),
            InputSpec(kpVyhod.hour, 2), InputSpec(kpVyhod.minute, 2),
            InputSpec(kpZahod.hour, 2), InputSpec(kpZahod.minute, 2),
            InputSpec(sdachaStart.hour, 2), InputSpec(sdachaStart.minute, 2),
            InputSpec(sdachaEnd.hour, 2), InputSpec(sdachaEnd.minute, 2),
            InputSpec(sdachaFinal.hour, 2), InputSpec(sdachaFinal.minute, 2),
            InputSpec(locoNumberInput, 5),
            InputSpec(bruttoInput, 5),
            InputSpec(nettoInput, 5),
            InputSpec(axlesInput, 3),
            InputSpec(condLengthInput, 3),
            InputSpec(fromKmInput, 4) { !byStations }, InputSpec(toKmInput, 4) { !byStations }
        ))

        findViewById<Button>(R.id.rpDoneButton).setOnClickListener {
            RouteDraftStore.draft = draft.copy(
                yavka = timeString(yavka),
                priemkaStart = timeString(priemkaStart),
                priemkaEnd = timeString(priemkaEnd),
                kpVyhod = timeString(kpVyhod),
                kpZahod = timeString(kpZahod),
                sdachaStart = timeString(sdachaStart),
                sdachaEnd = timeString(sdachaEnd),
                sdachaFinal = timeString(sdachaFinal),
                locoNumber = locoNumberInput.text.toString(),
                locoSeries = (seriesSpinner.selectedItem as? String) ?: "",
                bruttoT = bruttoInput.text.toString(),
                nettoT = nettoInput.text.toString(),
                axles = axlesInput.text.toString(),
                condLength = condLengthInput.text.toString(),
                byStations = byStations,
                fromStation = fromStationInput.text.toString(),
                toStation = toStationInput.text.toString(),
                fromKm = fromKmInput.text.toString(),
                toKm = toKmInput.text.toString(),
                direction = currentDirection()
            )
            finish()
        }
    }

    private fun refreshRouteTypeUi() {
        findViewById<Button>(R.id.rpRouteTypeToggle).text = if (byStations) "По станциям" else "По километрам"
        findViewById<LinearLayout>(R.id.rpStationsBlock).visibility = if (byStations) View.VISIBLE else View.GONE
        findViewById<LinearLayout>(R.id.rpKmBlock).visibility = if (byStations) View.GONE else View.VISIBLE
    }

    private fun currentDirection(): Direction {
        val (fromPos, toPos) = if (byStations) {
            stationChainageM[fromStationInput.text.toString()] to stationChainageM[toStationInput.text.toString()]
        } else {
            fromKmInput.text.toString().toDoubleOrNull() to toKmInput.text.toString().toDoubleOrNull()
        }
        return if (fromPos != null && toPos != null && toPos < fromPos) Direction.ODD else Direction.EVEN
    }

    /** Машинист: "чётно это уже само определяется" — см. doc-комментарий в RouteEntry.kt. */
    private fun recomputeDirection() {
        val d = currentDirection()
        findViewById<TextView>(R.id.rpDirectionText).text =
            "Направление: ${if (d == Direction.EVEN) "чётное" else "нечётное"}"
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
