package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.AssistantBadges
import ru.traindriver.routes.route.AutopilotTrip
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.PersonName
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RouteWorkbook
import ru.traindriver.routes.route.TrainChange
import ru.traindriver.routes.route.compositions
import ru.traindriver.routes.route.differenceFrom

/**
 * Раздел 1 "Общие данные": явка и сдача, направление, приборы, помощник, электровоз с поездом,
 * кто сдал и принял. Читает и дописывает RouteDraftStore.draft; в RoutesStore черновик
 * записывает только кнопка "Сохранить" на хабе, RouteEntryActivity.
 */
class RoutePriemkaActivity : KeypadEntryActivity() {

    private var byStations = true
    private var branch = ""
    private var certificatePassed = false
    private var atHome: Boolean? = null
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
    private lateinit var fixedSpecs: List<InputSpec>

    private class AutopilotRow(val total: EditText, val autopilot: EditText, val percent: TextView, val error: View) {
        fun trip() = AutopilotTrip(total.text.toString(), autopilot.text.toString())
    }

    private val autopilotRows = mutableListOf<AutopilotRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_priemka)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        dateMillis = draft.dateMillis
        byStations = draft.byStations
        branch = draft.branch
        certificatePassed = draft.certificatePassed
        atHome = draft.atHome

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

        fromStation = StationButton(findViewById(R.id.rpFromStationButton), "Откуда", draft.fromStation) { onRouteChanged() }
        toStation = StationButton(findViewById(R.id.rpToStationButton), "Куда", draft.toStation) { onRouteChanged() }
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
        draft.autopilotTrips.ifEmpty { listOf(AutopilotTrip()) }.forEach { addAutopilotRow(it) }
        refreshAutopilot()
        findViewById<Button>(R.id.rpAddAutopilotButton).setOnClickListener {
            addAutopilotRow(AutopilotTrip())
            rebindKeypad()
        }
        draft.trainChanges.forEach { addTrainChange(it) }
        for (field in listOf(trainNumber, netto, brutto, axlesInput, condLengthInput)) field.doAfterTextChanged { refreshTrainChanges() }
        firstTrain = { it.copy(trainNumber = trainNumber.text.toString(), nettoT = netto.text.toString(), bruttoT = brutto.text.toString(), axles = axlesInput.text.toString(), condLength = condLengthInput.text.toString()) }
        refreshTrainChanges()
        findViewById<Button>(R.id.rpAddTrainChangeButton).setOnClickListener {
            addTrainChange(TrainChange())
            rebindKeypad()
            refreshTrainChanges()
        }
        val temperature = input(R.id.rpTemperatureInput, draft.temperatureC.trimStart('-', '+'))
        var belowZero = draft.temperatureC.isBlank() || draft.temperatureC.startsWith("-")
        findViewById<Button>(R.id.rpTemperatureSign).apply {
            fun refresh() { text = if (belowZero) "−" else "+" }
            refresh()
            setOnClickListener {
                belowZero = !belowZero
                refresh()
            }
        }

        findViewById<Button>(R.id.rpDatePrev).setOnClickListener { setDate(MoscowTime.shiftDays(dateMillis, -1)) }
        findViewById<Button>(R.id.rpDateNext).setOnClickListener { setDate(MoscowTime.shiftDays(dateMillis, 1)) }
        findViewById<Button>(R.id.rpDateText).setOnClickListener { DateChooser.show(this, dateMillis) { setDate(it) } }
        findViewById<Button>(R.id.rpCertificateToggle).setOnClickListener {
            certificatePassed = !certificatePassed
            refreshCertificate()
        }
        findViewById<Button>(R.id.rpBranchButton).setOnClickListener { chooseBranch() }
        findViewById<Button>(R.id.rpAtHomeButton).setOnClickListener {
            val byStation = RouteWorkbook.arrivesHome(withRoute(draft))
            val chosen = !(atHome ?: byStation)
            atHome = if (chosen == byStation) null else chosen
            refreshAtHome()
        }
        findViewById<Button>(R.id.rpRouteTypeToggle).setOnClickListener {
            byStations = !byStations
            refreshRouteType()
        }
        axlesInput.doAfterTextChanged { refreshLength() }
        condLengthInput.doAfterTextChanged { refreshLength() }
        fromKmInput.doAfterTextChanged { onRouteChanged() }
        toKmInput.doAfterTextChanged { onRouteChanged() }
        setDate(dateMillis)
        refreshCertificate()
        refreshRouteType()
        refreshLength()

        // Порядок стрелок — как строки на экране.
        fixedSpecs =
            listOf(InputSpec(routeNumber, 10)) +
                listOf(yavka, priemkaStart, priemkaEnd, sdachaPrevCrew, kpVyhod, kpZahod, sdachaStart, sdachaEnd, sdachaFinal).flatMap { it.specs() } +
                listOf(
                    InputSpec(fromKmInput, 4) { !byStations }, InputSpec(toKmInput, 4) { !byStations },
                    InputSpec(safetyDeviceNumber, 8), InputSpec(assistantBadge, 8),
                    InputSpec(locoNumber, 5), InputSpec(trainNumber, 5), InputSpec(netto, 5), InputSpec(brutto, 5),
                    InputSpec(axlesInput, 3), InputSpec(condLengthInput, 3)
                )
        temperatureSpec = InputSpec(temperature, 2)
        rebindKeypad()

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
                atHome = atHome,
                autopilotTrips = autopilotTrips(),
                trainChanges = trainChanges(),
                temperatureC = temperature.text.toString().let { if (belowZero && it.any { digit -> digit != '0' }) "-$it" else it }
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

    /** От этого зависит отдых: дома — по 2,61 и минимальный, в обороте — 50-100 %. */
    private fun refreshAtHome() {
        val home = atHome ?: RouteWorkbook.arrivesHome(withRoute(draft))
        findViewById<Button>(R.id.rpAtHomeButton).text = (if (home) "Да, поездка окончена" else "Нет, пункт оборота")
        findViewById<TextView>(R.id.rpAtHomeHint).text =
            (if (atHome == null) "Определено по станции прибытия, нажмите, чтобы поменять. " else "Отмечено вами. ") +
                (if (home) "Отдых считается домашний: 2,61 и минимальный." else "Отдых считается в обороте: 50–100 %.")
    }

    /** Карты свои у каждого месяца, поэтому их список меняется вместе с датой. */
    private fun setDate(millis: Long) {
        dateMillis = millis
        findViewById<Button>(R.id.rpDateText).text = DateChooser.label(millis)
        cardChoice.list = ChoiceList.cards(dateMillis)
    }

    private lateinit var temperatureSpec: InputSpec

    private fun rebindKeypad() = bindKeypad(fixedSpecs + trainChangeRows.flatMap { it.specs() } + autopilotRows.flatMap { listOf(InputSpec(it.total, 4), InputSpec(it.autopilot, 4)) } + temperatureSpec)

    private class TrainChangeRow(private val saved: TrainChange, val root: View, onChange: () -> Unit) {
        private fun input(id: Int, value: String) = root.findViewById<EditText>(id).apply { setText(value) }
        private val station = StationButton(root.findViewById(R.id.tcStation), "Где изменился состав", saved.place) { onChange() }
        private val train = input(R.id.tcTrain, saved.trainNumber)
        private val netto = input(R.id.tcNetto, saved.nettoT)
        private val brutto = input(R.id.tcBrutto, saved.bruttoT)
        private val axles = input(R.id.tcAxles, saved.axles)
        private val length = input(R.id.tcLength, saved.condLength)
        val difference: TextView = root.findViewById(R.id.tcDifference)

        init {
            for (field in listOf(train, netto, brutto, axles, length)) field.doAfterTextChanged { onChange() }
        }

        fun specs() = listOf(InputSpec(train, 5), InputSpec(netto, 5), InputSpec(brutto, 5), InputSpec(axles, 3), InputSpec(length, 3))

        /** Справка ВУ-45 на этот состав заполняется в своём разделе и здесь не теряется. */
        fun change() = saved.copy(
            place = station.value, trainNumber = train.text.toString(), nettoT = netto.text.toString(), bruttoT = brutto.text.toString(),
            axles = axles.text.toString(), condLength = length.text.toString()
        )
    }

    private val trainChangeRows = mutableListOf<TrainChangeRow>()
    /** Поезд с тем, что сейчас вписано выше. */
    private var firstTrain: (RouteEntry) -> RouteEntry = { it }

    private fun addTrainChange(saved: TrainChange) {
        val container = findViewById<LinearLayout>(R.id.rpTrainChangeContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_train_change, container, false)
        container.addView(root)
        val row = TrainChangeRow(saved, root) { refreshTrainChanges() }
        root.findViewById<Button>(R.id.tcRemove).setOnClickListener {
            fun remove() {
                container.removeView(root)
                trainChangeRows.remove(row)
                rebindKeypad()
                refreshTrainChanges()
            }
            if (row.change() == TrainChange()) remove()
            else AlertDialog.Builder(this).setMessage("Удалить изменение состава? Справка ВУ-45 на этот состав тоже удалится.")
                .setPositiveButton("Удалить") { _, _ -> remove() }.setNegativeButton("Отмена", null).show()
        }
        trainChangeRows.add(row)
    }

    private fun trainChanges() = trainChangeRows.map { it.change() }.filter { it != TrainChange() }

    private fun refreshTrainChanges() {
        val trains = firstTrain(draft).copy(trainChanges = trainChangeRows.map { it.change() }).compositions()
        trainChangeRows.forEachIndexed { i, row ->
            val change = row.change()
            row.difference.text = when {
                change == TrainChange() -> "Выберите станцию и впишите новые данные"
                change.place.isBlank() -> "Выберите станцию: без неё норму не посчитать"
                else -> trains[i + 1].differenceFrom(trains[i]).ifEmpty { "Пока всё как было" }.replaceFirstChar { it.uppercase() }
            }
        }
    }

    private fun autopilotTrips() = autopilotRows.map { it.trip() }.filter { it != AutopilotTrip() }

    private fun addAutopilotRow(saved: AutopilotTrip) {
        val container = findViewById<LinearLayout>(R.id.rpAutopilotContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_autopilot, container, false)
        container.addView(root)
        val row = AutopilotRow(
            root.findViewById(R.id.apTotalKm), root.findViewById(R.id.apAutopilotKm),
            root.findViewById(R.id.apPercentText), root.findViewById(R.id.apErrorText)
        )
        row.total.setText(saved.totalKm)
        row.autopilot.setText(saved.autopilotKm)
        for (field in listOf(row.total, row.autopilot)) field.doAfterTextChanged { refreshAutopilot() }
        root.findViewById<Button>(R.id.apRemoveButton).setOnClickListener {
            container.removeView(root)
            autopilotRows.remove(row)
            rebindKeypad()
            refreshAutopilot()
        }
        autopilotRows.add(row)
    }

    private fun refreshAutopilot() {
        for (row in autopilotRows) {
            // Пока второе число не набрано, процента ещё нет.
            row.percent.text = row.trip().takeIf { it.autopilotKm.isNotBlank() }?.percent()?.let { "$it %" } ?: "—"
            row.error.visibility = if (row.trip().isWrong() && row.trip().totalKm.isNotBlank()) View.VISIBLE else View.GONE
        }
        val trips = autopilotTrips()
        val percent = AutopilotTrip.percent(trips)
        findViewById<TextView>(R.id.rpAutopilotTotalText).text = "Общий % автоведения: " + when {
            percent != null -> "$percent % (${trips.sumOf { it.autopilotKm.toIntOrNull() ?: 0 }} из ${trips.sumOf { it.totalKm.toIntOrNull() ?: 0 }} км)"
            trips.isEmpty() && draft.autopilotPercent.isNotBlank() -> "${draft.autopilotPercent} % (вписан раньше)"
            else -> "—"
        }
    }

    private fun refreshCertificate() {
        findViewById<Button>(R.id.rpCertificateToggle).text = if (certificatePassed) "Передал" else "Нет"
    }

    private fun refreshRouteType() {
        findViewById<Button>(R.id.rpRouteTypeToggle).text = if (byStations) "По станциям" else "По километрам"
        findViewById<View>(R.id.rpStationsBlock).visibility = if (byStations) View.VISIBLE else View.GONE
        findViewById<View>(R.id.rpKmBlock).visibility = if (byStations) View.GONE else View.VISIBLE
        refreshAtHome()
        refreshDirection()
        refreshKeypadTargets()
    }

    /** Километры после Карымской на востоке и на юге одинаковые, поэтому про такой спрашиваем сразу. */
    private fun onRouteChanged() {
        refreshDirection()
        if (branch.isBlank() && withRoute(draft).needsBranchChoice()) chooseBranch()
    }

    private fun chooseBranch() {
        val branches = arrayOf(LineStations.BRANCH_EAST, LineStations.BRANCH_SOUTH)
        AlertDialog.Builder(this).setTitle("На каком направлении?")
            .setItems(branches) { _, which ->
                branch = branches[which]
                refreshDirection()
            }
            .setNegativeButton("Отмена", null)
            .show()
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
        val known = route.routeBranch()
        findViewById<Button>(R.id.rpBranchButton).apply {
            isEnabled = known == null
            text = known ?: "${branch.ifBlank { if (route.needsBranchChoice()) "Выберите: восток или юг" else "Выбрать" }}  ▾"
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
