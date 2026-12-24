package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.AssistantBadges
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.PersonName
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/**
 * Раздел 1 "Общие данные": явка и сдача, направление, приборы, помощник, электровоз с поездом,
 * кто сдал и принял. Читает и дописывает RouteDraftStore.draft; в RoutesStore черновик
 * записывает только кнопка "Сохранить" на хабе, RouteEntryActivity.
 */
class RoutePriemkaActivity : KeypadEntryActivity() {

    private var byStations = true
    private var branch = ""
    private var certificatePassed = false
    private var dateMillis = 0L
    private lateinit var draft: RouteEntry
    private lateinit var fromStation: StationButton
    private lateinit var toStation: StationButton
    private lateinit var fromKmInput: EditText
    private lateinit var toKmInput: EditText
    private lateinit var seriesChoice: ChoiceButton
    private lateinit var cardChoice: ChoiceButton
    private lateinit var condLengthInput: EditText
    private lateinit var axlesInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_priemka)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        dateMillis = draft.dateMillis
        byStations = draft.byStations
        branch = draft.branch
        certificatePassed = draft.certificatePassed

        val routeNumber = input(R.id.rpRouteNumberInput, draft.routeNumber)
        val yavka = timeRow(R.id.rpYavkaRow, "Явка", draft.yavka)
        val priemkaStart = timeRow(R.id.rpPriemkaStartRow, "Начало приёмки", draft.priemkaStart)
        val priemkaEnd = timeRow(R.id.rpPriemkaEndRow, "Окончание приёмки", draft.priemkaEnd)
        val sdachaPrevCrew = timeRow(R.id.rpSdachaPrevCrewRow, "Сдача предыдущей бригады", draft.sdachaPrevCrew)
        val kpVyhod = timeRow(R.id.rpKpVyhodRow, "Выход КП", draft.kpVyhod)
        val kpZahod = timeRow(R.id.rpKpZahodRow, "Заход КП", draft.kpZahod)
        val sdachaStart = timeRow(R.id.rpSdachaStartRow, "Начало сдачи локомотива", draft.sdachaStart)
        val sdachaEnd = timeRow(R.id.rpSdachaEndRow, "Окончание сдачи локомотива", draft.sdachaEnd)
        val sdachaFinal = timeRow(R.id.rpSdachaFinalRow, "Сдача", draft.sdachaFinal)

        fromStation = StationButton(findViewById(R.id.rpFromStationButton), "Откуда", draft.fromStation) { refreshDirection() }
        toStation = StationButton(findViewById(R.id.rpToStationButton), "Куда", draft.toStation) { refreshDirection() }
        fromKmInput = input(R.id.rpFromKmInput, draft.fromKm)
        toKmInput = input(R.id.rpToKmInput, draft.toKm)

        val safetyDeviceNumber = input(R.id.rpSafetyDeviceNumberInput, draft.safetyDeviceNumber)
        val safetyDevice = choice(R.id.rpSafetyDeviceButton, ChoiceList.SAFETY_DEVICES, draft.safetyDeviceType, next = safetyDeviceNumber)
        val cassette = choice(R.id.rpCassetteButton, ChoiceList.CASSETTES, draft.cassetteNumber)
        val usavp = choice(R.id.rpUsavpButton, ChoiceList.USAVP, draft.usavpNumber)
        cardChoice = choice(R.id.rpCardButton, ChoiceList.cards(dateMillis), draft.cardNumber)

        val assistantBadge = input(R.id.rpAssistantBadgeInput, draft.assistantBadge)
        val assistant = choice(R.id.rpAssistantButton, ChoiceList.ASSISTANTS, draft.assistantDriver, next = assistantBadge) {
            assistantBadge.setText(AssistantBadges.find(this, it))
        }

        val locoNumber = input(R.id.rpLocoNumberInput, draft.locoNumber)
        seriesChoice = choice(R.id.rpSeriesButton, ChoiceList.SERIES, draft.locoSeries, next = locoNumber) { refreshLength() }
        val depot = choice(R.id.rpDepotButton, ChoiceList.DEPOTS, draft.depotAssignment)
        val trainNumber = input(R.id.rpTrainNumberInput, draft.trainNumber)
        val netto = input(R.id.rpNettoInput, draft.nettoT)
        val brutto = input(R.id.rpBruttoInput, draft.bruttoT)
        axlesInput = input(R.id.rpAxlesInput, draft.axles)
        condLengthInput = input(R.id.rpCondLengthInput, draft.condLength)

        val handoverRole = choice(R.id.rpHandoverRoleButton, ChoiceList.HANDOVER_ROLES, draft.handoverRole)
        val handoverName = nameInput(R.id.rpHandoverNameInput, draft.handoverName)
        val receiverRole = choice(R.id.rpReceiverRoleButton, ChoiceList.RECEIVER_ROLES, draft.receiverRole)
        val receiverName = nameInput(R.id.rpReceiverNameInput, draft.receiverName)
        val autopilot = input(R.id.rpAutopilotInput, draft.autopilotPercent)
        val temperature = input(R.id.rpTemperatureInput, draft.temperatureC)

        findViewById<Button>(R.id.rpDatePrev).setOnClickListener { shiftDate(-1) }
        findViewById<Button>(R.id.rpDateNext).setOnClickListener { shiftDate(1) }
        findViewById<Button>(R.id.rpCertificateToggle).setOnClickListener {
            certificatePassed = !certificatePassed
            refreshCertificate()
        }
        findViewById<Button>(R.id.rpBranchButton).setOnClickListener {
            branch = if (branch == LineStations.BRANCH_EAST) LineStations.BRANCH_SOUTH else LineStations.BRANCH_EAST
            refreshDirection()
        }
        findViewById<Button>(R.id.rpRouteTypeToggle).setOnClickListener {
            byStations = !byStations
            refreshRouteType()
        }
        axlesInput.doAfterTextChanged { refreshLength() }
        condLengthInput.doAfterTextChanged { refreshLength() }
        fromKmInput.doAfterTextChanged { refreshDirection() }
        toKmInput.doAfterTextChanged { refreshDirection() }
        shiftDate(0)
        refreshCertificate()
        refreshRouteType()
        refreshLength()

        // Порядок стрелок — как строки на экране.
        bindKeypad(
            listOf(InputSpec(routeNumber, 10)) +
                listOf(yavka, priemkaStart, priemkaEnd, sdachaPrevCrew, kpVyhod, kpZahod, sdachaStart, sdachaEnd, sdachaFinal).flatMap { it.specs() } +
                listOf(
                    InputSpec(fromKmInput, 4) { !byStations }, InputSpec(toKmInput, 4) { !byStations },
                    InputSpec(safetyDeviceNumber, 8), InputSpec(assistantBadge, 8),
                    InputSpec(locoNumber, 5), InputSpec(trainNumber, 5), InputSpec(netto, 5), InputSpec(brutto, 5),
                    InputSpec(axlesInput, 3), InputSpec(condLengthInput, 3), InputSpec(autopilot, 3)
                )
        )

        findViewById<Button>(R.id.rpDoneButton).setOnClickListener { finish() }
        autosave { current ->
            AssistantBadges.remember(this, assistant.value, assistantBadge.text.toString())
            withRoute(current).copy(
                dateMillis = dateMillis,
                routeNumber = routeNumber.text.toString(),
                yavka = yavka.value,
                priemkaStart = priemkaStart.value,
                priemkaEnd = priemkaEnd.value,
                sdachaPrevCrew = sdachaPrevCrew.value,
                kpVyhod = kpVyhod.value,
                kpZahod = kpZahod.value,
                sdachaStart = sdachaStart.value,
                sdachaEnd = sdachaEnd.value,
                sdachaFinal = sdachaFinal.value,
                safetyDeviceType = safetyDevice.value,
                safetyDeviceNumber = safetyDeviceNumber.text.toString(),
                cassetteNumber = cassette.value,
                usavpNumber = usavp.value,
                cardNumber = cardChoice.value,
                assistantDriver = assistant.value,
                assistantBadge = assistantBadge.text.toString(),
                locoSeries = seriesChoice.value,
                locoNumber = locoNumber.text.toString(),
                depotAssignment = depot.value,
                trainNumber = trainNumber.text.toString(),
                nettoT = netto.text.toString(),
                bruttoT = brutto.text.toString(),
                axles = axlesInput.text.toString(),
                condLength = condLengthInput.text.toString(),
                handoverRole = handoverRole.value,
                handoverName = PersonName.format(handoverName.text.toString()),
                receiverRole = receiverRole.value,
                receiverName = PersonName.format(receiverName.text.toString()),
                certificatePassed = certificatePassed,
                autopilotPercent = autopilot.text.toString(),
                temperatureC = temperature.text.toString()
            )
        }
    }

    private fun withRoute(entry: RouteEntry): RouteEntry {
        val route = entry.copy(
            byStations = byStations, fromStation = fromStation.value, toStation = toStation.value,
            fromKm = fromKmInput.text.toString(), toKm = toKmInput.text.toString(), branch = branch
        )
        return route.copy(direction = if (route.isEven() == false) Direction.ODD else Direction.EVEN)
    }

    /** Карты свои у каждого месяца, поэтому их список меняется вместе с датой. */
    private fun shiftDate(days: Int) {
        dateMillis = MoscowTime.shiftDays(dateMillis, days)
        findViewById<TextView>(R.id.rpDateText).text = MoscowTime.format("dd.MM.yyyy").format(dateMillis)
        cardChoice.list = ChoiceList.cards(dateMillis)
    }

    private fun refreshCertificate() {
        findViewById<Button>(R.id.rpCertificateToggle).text = if (certificatePassed) "Передал" else "Нет"
    }

    private fun refreshRouteType() {
        findViewById<Button>(R.id.rpRouteTypeToggle).text = if (byStations) "По станциям" else "По километрам"
        findViewById<View>(R.id.rpStationsBlock).visibility = if (byStations) View.VISIBLE else View.GONE
        findViewById<View>(R.id.rpKmBlock).visibility = if (byStations) View.GONE else View.VISIBLE
        refreshDirection()
        refreshKeypadTargets()
    }

    /** Чётное или нечётное определяется само. Восток или юг — тоже, если станция уже на ветке;
     *  иначе (до Карымской или по километрам) выбирает машинист. */
    private fun refreshDirection() {
        val route = withRoute(draft)
        findViewById<TextView>(R.id.rpDirectionText).text = "Направление: " + when (route.isEven()) {
            true -> "чётное"
            false -> "нечётное"
            null -> "—"
        }
        val known = if (byStations) listOf(route.fromStation, route.toStation).firstNotNullOfOrNull { LineStations.branchOf(it) } else null
        findViewById<Button>(R.id.rpBranchButton).apply {
            isEnabled = known == null
            text = known ?: "${branch.ifBlank { "Выбрать" }}  ▾"
        }
    }

    private fun refreshLength() {
        val lengthM = condLengthInput.text.toString().toDoubleOrNull()?.let { LocomotiveTable.lengthMeters(seriesChoice.value, it) }
        val freightWagons = axlesInput.text.toString().toDoubleOrNull()?.div(4.0)
        findViewById<TextView>(R.id.rpLengthComputedText).text =
            "Длина: ${lengthM?.let { "${trimNum(it)} м" } ?: "—"}\n" +
                "Вагонов: грузовых ${freightWagons?.let { trimNum(it) } ?: "—"}, пассажирских ${lengthM?.let { trimNum(it / 25.0) } ?: "—"}"
    }

    private fun trimNum(value: Double): String {
        val rounded = Math.round(value * 100) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString().replace('.', ',')
    }

    private fun input(id: Int, saved: String): EditText = findViewById<EditText>(id).apply { setText(saved) }

    /** Фамилия принимает обычный вид, как только поле дописали и перешли дальше. */
    private fun nameInput(id: Int, saved: String): EditText = input(id, PersonName.format(saved)).apply {
        setOnFocusChangeListener { _, focused ->
            if (focused) return@setOnFocusChangeListener
            val formatted = PersonName.format(text.toString())
            if (formatted != text.toString()) setText(formatted)
        }
    }

    private fun choice(id: Int, list: ChoiceList, saved: String, next: EditText? = null, onChange: (String) -> Unit = {}) =
        ChoiceButton(findViewById(id), list, saved, next = next, onChange = onChange)

    private fun timeRow(containerId: Int, label: String, saved: String): TimeField {
        val container = findViewById<LinearLayout>(containerId)
        val row = LayoutInflater.from(this).inflate(R.layout.row_time_field, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.timeFieldLabel).text = label
        return TimeField(row, R.id.timeFieldHour, R.id.timeFieldMinute).apply { value = saved }
    }
}
