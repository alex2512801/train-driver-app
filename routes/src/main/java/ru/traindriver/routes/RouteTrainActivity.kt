package ru.traindriver.routes

import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.isPassed
import ru.traindriver.routes.route.AutopilotTrip
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.PersonName
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.TrainChange
import ru.traindriver.routes.route.TrainFields
import ru.traindriver.routes.route.TrainWindow
import ru.traindriver.routes.route.compositions
import ru.traindriver.routes.route.differenceFrom

/** Раздел 2 "Электровоз и поезд": электровоз, состав и его изменения в пути, приборы безопасности,
 *  кто сдал и принял, автоведение. Время и направление — в [RoutePriemkaActivity]. */
class RouteTrainActivity : KeypadEntryActivity() {

    private var certificatePassed = false
    private lateinit var draft: RouteEntry
    private lateinit var seriesChoice: ChoiceButton
    private lateinit var condLengthInput: EditText
    private lateinit var axlesInput: EditText
    private lateinit var trainSpecs: List<InputSpec>
    private lateinit var deviceSpec: InputSpec

    private class AutopilotRow(val total: EditText, val autopilot: EditText, val percent: TextView, val error: View) {
        fun trip() = AutopilotTrip(total.text.toString(), autopilot.text.toString())
    }

    private val autopilotRows = mutableListOf<AutopilotRow>()
    private val camera = ScreenCamera(this, ScreenCamera.TRAIN, ::showTrain)
    /** Записать прочитанное с фото в поля; чего не прочитали, остаётся как было. */
    private var fill: (TrainFields) -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_train)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        certificatePassed = draft.certificatePassed
        val safetyDeviceNumber = input(R.id.rpSafetyDeviceNumberInput, draft.safetyDeviceNumber)
        val safetyDevice = choice(R.id.rpSafetyDeviceButton, ChoiceList.SAFETY_DEVICES, draft.safetyDeviceType, next = safetyDeviceNumber)
        val cassette = choice(R.id.rpCassetteButton, ChoiceList.CASSETTES, draft.cassetteNumber)
        val usavp = choice(R.id.rpUsavpButton, ChoiceList.USAVP, draft.usavpNumber)
        val card = choice(R.id.rpCardButton, ChoiceList.cards(draft.dateMillis), draft.cardNumber)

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

        findViewById<Button>(R.id.rpCertificateToggle).setOnClickListener {
            certificatePassed = !certificatePassed
            refreshCertificate()
        }
        axlesInput.doAfterTextChanged { refreshLength() }
        condLengthInput.doAfterTextChanged { refreshLength() }
        refreshCertificate()
        refreshLength()

        // Порядок стрелок — как строки на экране.
        trainSpecs = listOf(
            InputSpec(locoNumber, 5, pair = true), InputSpec(trainNumber, 5), InputSpec(netto, 5), InputSpec(brutto, 5), InputSpec(axlesInput, 3), InputSpec(condLengthInput, 3)
        )
        deviceSpec = InputSpec(safetyDeviceNumber, 8)
        temperatureSpec = InputSpec(temperature, 2)
        rebindKeypad()

        findViewById<Button>(R.id.rpPhotoButton).setOnClickListener { camera.start() }
        fill = { read ->
            currentFocus?.clearFocus()
            read.series?.let { seriesChoice.fill(it) }
            read.depot?.let { depot.fill(it) }
            read.crew?.let { handoverRole.fill(it) }
            for ((field, value) in listOf(
                locoNumber to read.locoNumber, trainNumber to read.trainNumber, netto to read.nettoT, brutto to read.bruttoT,
                axlesInput to read.axles, condLengthInput to read.condLength, handoverName to read.driver
            )) if (value != null) field.setText(value)
        }
        findViewById<Button>(R.id.rpDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                safetyDeviceType = safetyDevice.value,
                safetyDeviceNumber = safetyDeviceNumber.text.toString(),
                cassetteNumber = cassette.value,
                usavpNumber = usavp.value,
                cardNumber = card.value,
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
                autopilotTrips = autopilotTrips(),
                trainChanges = trainChanges(),
                temperatureC = temperature.text.toString().let { if (belowZero && it.any { digit -> digit != '0' }) "-$it" else it }
            )
        }
    }

    /** Прочитанное показывается рядом со снимком: в поля идёт только после проверки глазами. */
    private fun showTrain(train: TrainWindow.Train, photo: Bitmap) {
        val read = TrainFields.of(train, ChoiceList.DEPOTS.options(this, ""), knownNames(this))
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_meter_readings, null)
        view.findViewById<ImageView>(R.id.mrPhoto).setImageBitmap(photo)
        view.findViewById<TextView>(R.id.mrText).apply {
            text = read.lines().joinToString("\n") { (name, value) -> "$name: ${value ?: "не прочиталось"}" }
            textSize = 16f
        }
        view.findViewById<TextView>(R.id.mrWarning).apply {
            text = read.warnings.joinToString("\n")
            visibility = if (read.warnings.isEmpty()) View.GONE else View.VISIBLE
        }
        val dialog = AlertDialog.Builder(this).setTitle("Сверьте с фото").setView(view).setNegativeButton("Отмена", null).create()
        view.findViewById<Button>(R.id.mrSdano).apply {
            text = "Записать в маршрут"
            setOnClickListener {
                fill(read)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private lateinit var temperatureSpec: InputSpec

    private fun rebindKeypad() = bindKeypad(trainSpecs + trainChangeRows.flatMap { it.specs() } + deviceSpec + autopilotRows.flatMap { listOf(InputSpec(it.total, 4), InputSpec(it.autopilot, 4)) } + temperatureSpec)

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
        findViewById<Button>(R.id.rpCertificateToggle).text = when {
            !certificatePassed -> "Нет"
            draft.extraCertificates.isEmpty() -> "Передал"
            else -> draft.copy(certificatePassed = true).let { entry -> "Передал справку ${(0..entry.trainChanges.size + entry.extraCertificates.size).first { entry.isPassed(it) } + 1}" }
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
}
