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
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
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
    private var branch = ""
    private var certificatePassed = false
    private var stationChainageM: Map<String, Double> = emptyMap()
    private var borzyaStationNames: Set<String> = emptySet()
    private lateinit var fromStationInput: AutoCompleteTextView
    private lateinit var toStationInput: AutoCompleteTextView
    private lateinit var fromKmInput: EditText
    private lateinit var toKmInput: EditText
    private lateinit var seriesSpinner: Spinner
    private lateinit var condLengthInput: EditText
    private lateinit var axlesInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_priemka)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        val yavka = inflateTimeRow(R.id.rpYavkaRow, "Явка")
        val priemkaStart = inflateTimeRow(R.id.rpPriemkaStartRow, "Начало приёмки эл-за")
        val priemkaEnd = inflateTimeRow(R.id.rpPriemkaEndRow, "Окончание приёмки эл-за")
        val sdachaPrevCrew = inflateTimeRow(R.id.rpSdachaPrevCrewRow, "Сдача предыдущей бригады")
        val kpVyhod = inflateTimeRow(R.id.rpKpVyhodRow, "Выход КП")
        val kpZahod = inflateTimeRow(R.id.rpKpZahodRow, "Заход КП (в депо)")
        val sdachaStart = inflateTimeRow(R.id.rpSdachaStartRow, "Начало сдачи эл-за")
        val sdachaEnd = inflateTimeRow(R.id.rpSdachaEndRow, "Окончание сдачи эл-за")
        val sdachaFinal = inflateTimeRow(R.id.rpSdachaFinalRow, "Сдача (окончательная)")

        val routeNumberInput = findViewById<EditText>(R.id.rpRouteNumberInput)
        val locoNumberInput = findViewById<EditText>(R.id.rpLocoNumberInput)
        val bruttoInput = findViewById<EditText>(R.id.rpBruttoInput)
        val nettoInput = findViewById<EditText>(R.id.rpNettoInput)
        axlesInput = findViewById(R.id.rpAxlesInput)
        condLengthInput = findViewById(R.id.rpCondLengthInput)
        seriesSpinner = findViewById(R.id.rpSeriesSpinner)
        val depotChoice = ChoiceButton(findViewById(R.id.rpDepotButton), ChoiceList.DEPOTS, draft.depotAssignment)
        val trainNumberInput = findViewById<EditText>(R.id.rpTrainNumberInput)
        val temperatureInput = findViewById<EditText>(R.id.rpTemperatureInput)
        val safetyDeviceNumberInput = findViewById<EditText>(R.id.rpSafetyDeviceNumberInput)
        val safetyDeviceChoice = ChoiceButton(findViewById(R.id.rpSafetyDeviceButton), ChoiceList.SAFETY_DEVICES, draft.safetyDeviceType, next = safetyDeviceNumberInput)
        val cassetteChoice = ChoiceButton(findViewById(R.id.rpCassetteButton), ChoiceList.CASSETTES, draft.cassetteNumber)
        val usavpChoice = ChoiceButton(findViewById(R.id.rpUsavpButton), ChoiceList.USAVP, draft.usavpNumber)
        val cardChoice = ChoiceButton(findViewById(R.id.rpCardButton), ChoiceList.cards(draft.dateMillis), draft.cardNumber)
        val assistantChoice = ChoiceButton(findViewById(R.id.rpAssistantButton), ChoiceList.ASSISTANTS, draft.assistantDriver)
        val handoverRoleChoice = ChoiceButton(findViewById(R.id.rpHandoverRoleButton), ChoiceList.HANDOVER_ROLES, draft.handoverRole)
        val handoverNameInput = findViewById<EditText>(R.id.rpHandoverNameInput)

        val seriesNames = listOf(LocomotiveTable.NOT_SELECTED) + LocomotiveTable.SERIES
        seriesSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, seriesNames)

        setTime(yavka, draft.yavka)
        setTime(priemkaStart, draft.priemkaStart)
        setTime(priemkaEnd, draft.priemkaEnd)
        setTime(sdachaPrevCrew, draft.sdachaPrevCrew)
        setTime(kpVyhod, draft.kpVyhod)
        setTime(kpZahod, draft.kpZahod)
        setTime(sdachaStart, draft.sdachaStart)
        setTime(sdachaEnd, draft.sdachaEnd)
        setTime(sdachaFinal, draft.sdachaFinal)
        routeNumberInput.setText(draft.routeNumber)
        locoNumberInput.setText(draft.locoNumber)
        bruttoInput.setText(draft.bruttoT)
        nettoInput.setText(draft.nettoT)
        axlesInput.setText(draft.axles)
        condLengthInput.setText(draft.condLength)
        trainNumberInput.setText(draft.trainNumber)
        temperatureInput.setText(draft.temperatureC)
        safetyDeviceNumberInput.setText(draft.safetyDeviceNumber)
        handoverNameInput.setText(draft.handoverName)
        val receiverRoleChoice = ChoiceButton(findViewById(R.id.rpReceiverRoleButton), ChoiceList.RECEIVER_ROLES, draft.receiverRole)
        val receiverNameInput = findViewById<EditText>(R.id.rpReceiverNameInput).apply { setText(draft.receiverName) }
        certificatePassed = draft.certificatePassed
        findViewById<Button>(R.id.rpCertificateToggle).setOnClickListener {
            certificatePassed = !certificatePassed
            refreshCertificateUi()
        }
        refreshCertificateUi()
        if (draft.locoSeries.isNotBlank()) {
            seriesSpinner.setSelection(seriesNames.indexOf(draft.locoSeries).coerceAtLeast(0))
        }

        val lengthWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshLengthUi()
        }
        condLengthInput.addTextChangedListener(lengthWatcher)
        axlesInput.addTextChangedListener(lengthWatcher)
        seriesSpinner.setOnTouchListener { view, _ ->
            view.rootView.findFocus()?.clearFocus()
            false
        }
        seriesSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) = refreshLengthUi()
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        // Маршрут — машинист: "чётно это уже само определяется", считается из откуда/куда.
        byStations = draft.byStations
        branch = draft.branch
        findViewById<Button>(R.id.rpBranchButton).setOnClickListener {
            branch = if (branch == LineStations.BRANCH_SOUTH) LineStations.BRANCH_EAST else LineStations.BRANCH_SOUTH
            refreshBranchText()
        }
        fromStationInput = findViewById(R.id.rpFromStationInput)
        toStationInput = findViewById(R.id.rpToStationInput)
        fromKmInput = findViewById(R.id.rpFromKmInput)
        toKmInput = findViewById(R.id.rpToKmInput)

        val mainStations = StationAssetLoader.loadStations(this)
        val borzyaStations = StationAssetLoader.loadStations(this, "track_stations_borzya.json")
        val allStations = mainStations + borzyaStations
        stationChainageM = allStations.groupBy { it.name }.mapValues { (_, list) -> list.first().chainageM }
        borzyaStationNames = borzyaStations.map { it.name }.toSet() - mainStations.map { it.name }.toSet()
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
        refreshLengthUi()

        bindKeypad(listOf(
            InputSpec(yavka.hour, 2, 23), InputSpec(yavka.minute, 2, 59),
            InputSpec(priemkaStart.hour, 2, 23), InputSpec(priemkaStart.minute, 2, 59),
            InputSpec(priemkaEnd.hour, 2, 23), InputSpec(priemkaEnd.minute, 2, 59),
            InputSpec(sdachaPrevCrew.hour, 2, 23), InputSpec(sdachaPrevCrew.minute, 2, 59),
            InputSpec(kpVyhod.hour, 2, 23), InputSpec(kpVyhod.minute, 2, 59),
            InputSpec(kpZahod.hour, 2, 23), InputSpec(kpZahod.minute, 2, 59),
            InputSpec(sdachaStart.hour, 2, 23), InputSpec(sdachaStart.minute, 2, 59),
            InputSpec(sdachaEnd.hour, 2, 23), InputSpec(sdachaEnd.minute, 2, 59),
            InputSpec(sdachaFinal.hour, 2, 23), InputSpec(sdachaFinal.minute, 2, 59),
            InputSpec(locoNumberInput, 5),
            InputSpec(bruttoInput, 5),
            InputSpec(nettoInput, 5),
            InputSpec(axlesInput, 3),
            InputSpec(condLengthInput, 3),
            InputSpec(trainNumberInput, 5),
            InputSpec(safetyDeviceNumberInput, 8),
            InputSpec(fromKmInput, 4) { !byStations }, InputSpec(toKmInput, 4) { !byStations }
        ))

        findViewById<Button>(R.id.rpDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                routeNumber = routeNumberInput.text.toString(),
                yavka = timeString(yavka),
                priemkaStart = timeString(priemkaStart),
                priemkaEnd = timeString(priemkaEnd),
                sdachaPrevCrew = timeString(sdachaPrevCrew),
                kpVyhod = timeString(kpVyhod),
                kpZahod = timeString(kpZahod),
                sdachaStart = timeString(sdachaStart),
                sdachaEnd = timeString(sdachaEnd),
                sdachaFinal = timeString(sdachaFinal),
                locoNumber = locoNumberInput.text.toString(),
                locoSeries = LocomotiveTable.selectedSeries(seriesSpinner.selectedItem),
                bruttoT = bruttoInput.text.toString(),
                nettoT = nettoInput.text.toString(),
                axles = axlesInput.text.toString(),
                condLength = condLengthInput.text.toString(),
                depotAssignment = depotChoice.value,
                trainNumber = trainNumberInput.text.toString(),
                temperatureC = temperatureInput.text.toString(),
                safetyDeviceType = safetyDeviceChoice.value,
                safetyDeviceNumber = safetyDeviceNumberInput.text.toString(),
                cassetteNumber = cassetteChoice.value,
                usavpNumber = usavpChoice.value,
                cardNumber = cardChoice.value,
                assistantDriver = assistantChoice.value,
                handoverRole = handoverRoleChoice.value,
                handoverName = handoverNameInput.text.toString(),
                receiverRole = receiverRoleChoice.value,
                receiverName = receiverNameInput.text.toString(),
                certificatePassed = certificatePassed,
                byStations = byStations,
                fromStation = fromStationInput.text.toString(),
                toStation = toStationInput.text.toString(),
                fromKm = fromKmInput.text.toString(),
                toKm = toKmInput.text.toString(),
                direction = currentDirection(),
                branch = branch
            )
        }
    }

    private fun refreshCertificateUi() {
        findViewById<Button>(R.id.rpCertificateToggle).text = if (certificatePassed) "Передал" else "Нет"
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
        refreshBranchText()
    }

    /** Второе "направление" — машинист: "на восток или на юг... на юг это идёт на Борзю, а на
     *  восток на Чернышевск" — ветка (развилка на Карымской), не чётное/нечётное. Определяется
     *  по тому, в список станций какой ветки входит "откуда"/"куда" (список станций ветки
     *  Карымская-Борзя загружен отдельно, см. track_stations_borzya.json). */
    private fun refreshBranchText() {
        val from = fromStationInput.text.toString()
        val to = toStationInput.text.toString()
        val farthestKm = listOf(fromKmInput, toKmInput).mapNotNull { it.text.toString().toIntOrNull() }.maxOrNull() ?: 0
        val branchButton = findViewById<Button>(R.id.rpBranchButton)
        branchButton.visibility = if (!byStations && farthestKm > LineStations.KM_KARYMSKAYA) View.VISIBLE else View.GONE
        branchButton.text = "Ветка: ${branch.ifBlank { "выбрать" }}"
        val text = if (!byStations) {
            ""
        } else if (from in borzyaStationNames || to in borzyaStationNames) {
            "Ветка: Юг (Борзя)"
        } else if (from.isNotBlank() || to.isNotBlank()) {
            "Ветка: Восток (Чернышевск)"
        } else {
            "Ветка: —"
        }
        findViewById<TextView>(R.id.rpBranchText).text = text
    }

    private fun refreshLengthUi() {
        val condLengthValue = condLengthInput.text.toString().toDoubleOrNull()
        val series = (seriesSpinner.selectedItem as? String) ?: ""
        val lengthM = condLengthValue?.let { LocomotiveTable.lengthMeters(series, it) }
        val axlesValue = axlesInput.text.toString().toDoubleOrNull()
        val freightWagons = axlesValue?.div(4.0)
        val passengerWagons = lengthM?.div(25.0)
        findViewById<TextView>(R.id.rpLengthComputedText).text =
            "Длина: %s   Вагонов: гр. %s / пасс. %s".format(
                lengthM?.let { trimNum(it) } ?: "—",
                freightWagons?.let { trimNum(it) } ?: "—",
                passengerWagons?.let { trimNum(it) } ?: "—"
            )
    }

    private fun trimNum(value: Double): String {
        val rounded = Math.round(value * 100) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString()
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
