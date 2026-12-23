package ru.traindriver.app

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import ru.traindriver.app.route.Direction
import ru.traindriver.app.route.RouteEntry
import ru.traindriver.app.route.RoutesStore
import ru.traindriver.app.route.StationAssetLoader

/**
 * "Новый маршрут" / редактирование записи — экран раздела "Маршруты". Набор полей — см.
 * doc-комментарий в RouteEntry.kt (по образцу настоящего маршрутного листа, который прислал
 * машинист). Открывается без EXTRA_ROUTE_ID для новой записи (прямо из главного меню, кнопка
 * "Новый маршрут"), с ним — для редактирования уже существующей (из списка в RoutesActivity).
 *
 * Ввод — своя общая цифровая клавиатура на все поля сразу (та же логика курсора/активного
 * поля, что в TrainParamsActivity/RestrictionsActivity), только список активных полей тут не
 * фиксированный: часть полей появляется/пропадает в зависимости от переключателей ("по
 * километрам" вместо станций, включено ли "следование пассажиром", поезд или УАЗ внутри
 * него) — поэтому вместо одного статичного orderedInputs здесь [currentInputs], которая
 * каждый раз заново собирает список ТОЛЬКО видимых сейчас полей по текущим значениям флагов,
 * а не по факту View.GONE где-то в дереве — так проще не ошибиться.
 */
class RouteEntryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROUTE_ID = "route_id"
    }

    private data class TimeField(val hour: EditText, val minute: EditText)
    private data class InputSpec(val view: EditText, val maxLength: Int, val isVisible: () -> Boolean)

    private val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))

    private var routeId: Long? = null
    private var dateMillis: Long = System.currentTimeMillis()
    private var byStations = true
    private var passengerLeg = false
    private var passVehicle = RouteEntry.VEHICLE_TRAIN
    private var computedDirection = Direction.EVEN

    private lateinit var yavka: TimeField
    private lateinit var priemkaStart: TimeField
    private lateinit var priemkaEnd: TimeField
    private lateinit var kpVyhod: TimeField
    private lateinit var kpZahod: TimeField
    private lateinit var sdachaStart: TimeField
    private lateinit var sdachaEnd: TimeField
    private lateinit var sdachaFinal: TimeField
    private lateinit var passYavka: TimeField
    private lateinit var passSdacha: TimeField
    private lateinit var passOtpr: TimeField
    private lateinit var passPrib: TimeField

    private lateinit var fromKmInput: EditText
    private lateinit var toKmInput: EditText
    private lateinit var passTrainNumberInput: EditText
    private lateinit var fromStationSpinner: Spinner
    private lateinit var toStationSpinner: Spinner

    /** Позиция (км+пк в метрах) каждой станции — для автоматического определения направления
     *  (см. [recomputeDirection]). Берём первое попавшееся значение по имени — направление в
     *  данных станции означает, к какому набору записей она относится, а не то, что физическая
     *  позиция станции отличается (см. doc-комментарий в DirectionSelection.kt). */
    private var stationChainageM: Map<String, Double> = emptyMap()

    private lateinit var allInputSpecs: List<InputSpec>
    private var activeIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        setContentView(R.layout.activity_route_entry)
        hideSystemUi()

        routeId = intent.getLongExtra(EXTRA_ROUTE_ID, -1L).takeIf { it != -1L }

        yavka = inflateTimeRow(R.id.reYavkaRow, "Явка")
        priemkaStart = inflateTimeRow(R.id.rePriemkaStartRow, "Начало приёмки эл-за")
        priemkaEnd = inflateTimeRow(R.id.rePriemkaEndRow, "Окончание приёмки эл-за")
        kpVyhod = inflateTimeRow(R.id.reKpVyhodRow, "Выход КП")
        kpZahod = inflateTimeRow(R.id.reKpZahodRow, "Заход КП (в депо)")
        sdachaStart = inflateTimeRow(R.id.reSdachaStartRow, "Начало сдачи эл-за")
        sdachaEnd = inflateTimeRow(R.id.reSdachaEndRow, "Окончание сдачи эл-за")
        sdachaFinal = inflateTimeRow(R.id.reSdachaFinalRow, "Сдача (окончательная)")
        passYavka = inflateTimeRow(R.id.rePassYavkaRow, "Явка")
        passSdacha = inflateTimeRow(R.id.rePassSdachaRow, "Сдача")
        passOtpr = inflateTimeRow(R.id.rePassOtprRow, "Отправление")
        passPrib = inflateTimeRow(R.id.rePassPribRow, "Прибытие")

        fromKmInput = findViewById(R.id.reFromKmInput)
        toKmInput = findViewById(R.id.reToKmInput)
        passTrainNumberInput = findViewById(R.id.rePassTrainNumberInput)
        fromStationSpinner = findViewById(R.id.reFromStationSpinner)
        toStationSpinner = findViewById(R.id.reToStationSpinner)

        val allStations = StationAssetLoader.loadStations(this) +
            StationAssetLoader.loadStations(this, "track_stations_borzya.json")
        stationChainageM = allStations.groupBy { it.name }.mapValues { (_, list) -> list.first().chainageM }
        val stationNames = allStations.map { it.name }.distinct().sorted()
        val stationAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, stationNames)
        fromStationSpinner.adapter = stationAdapter
        toStationSpinner.adapter = stationAdapter

        allInputSpecs = listOf(
            InputSpec(yavka.hour, 2) { true }, InputSpec(yavka.minute, 2) { true },
            InputSpec(priemkaStart.hour, 2) { true }, InputSpec(priemkaStart.minute, 2) { true },
            InputSpec(priemkaEnd.hour, 2) { true }, InputSpec(priemkaEnd.minute, 2) { true },
            InputSpec(kpVyhod.hour, 2) { true }, InputSpec(kpVyhod.minute, 2) { true },
            InputSpec(kpZahod.hour, 2) { true }, InputSpec(kpZahod.minute, 2) { true },
            InputSpec(sdachaStart.hour, 2) { true }, InputSpec(sdachaStart.minute, 2) { true },
            InputSpec(sdachaEnd.hour, 2) { true }, InputSpec(sdachaEnd.minute, 2) { true },
            InputSpec(sdachaFinal.hour, 2) { true }, InputSpec(sdachaFinal.minute, 2) { true },
            InputSpec(fromKmInput, 4) { !byStations }, InputSpec(toKmInput, 4) { !byStations },
            InputSpec(passYavka.hour, 2) { passengerLeg }, InputSpec(passYavka.minute, 2) { passengerLeg },
            InputSpec(passSdacha.hour, 2) { passengerLeg }, InputSpec(passSdacha.minute, 2) { passengerLeg },
            InputSpec(passOtpr.hour, 2) { passengerLeg }, InputSpec(passOtpr.minute, 2) { passengerLeg },
            InputSpec(passPrib.hour, 2) { passengerLeg }, InputSpec(passPrib.minute, 2) { passengerLeg },
            InputSpec(passTrainNumberInput, 5) { passengerLeg && passVehicle == RouteEntry.VEHICLE_TRAIN }
        )
        for (spec in allInputSpecs) {
            spec.view.setShowSoftInputOnFocus(false)
            spec.view.setOnClickListener { focusInput(spec.view) }
        }
        // Км "от/до" тоже влияют на направление, когда маршрут задан не станциями.
        val kmWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = recomputeDirection()
        }
        fromKmInput.addTextChangedListener(kmWatcher)
        toKmInput.addTextChangedListener(kmWatcher)

        val existing = routeId?.let { RoutesStore.find(this, it) }
        if (existing != null) {
            findViewById<TextView>(R.id.reHeaderText).text = "Маршрут от ${dateFormat.format(existing.dateMillis)}"
            findViewById<Button>(R.id.reDeleteButton).visibility = View.VISIBLE
            dateMillis = existing.dateMillis
            byStations = existing.byStations
            passengerLeg = existing.passengerLeg
            passVehicle = existing.passVehicle
            setTime(yavka, existing.yavka)
            setTime(priemkaStart, existing.priemkaStart)
            setTime(priemkaEnd, existing.priemkaEnd)
            setTime(kpVyhod, existing.kpVyhod)
            setTime(kpZahod, existing.kpZahod)
            setTime(sdachaStart, existing.sdachaStart)
            setTime(sdachaEnd, existing.sdachaEnd)
            setTime(sdachaFinal, existing.sdachaFinal)
            fromKmInput.setText(existing.fromKm)
            toKmInput.setText(existing.toKm)
            if (existing.fromStation.isNotBlank()) fromStationSpinner.setSelection(stationNames.indexOf(existing.fromStation).coerceAtLeast(0))
            if (existing.toStation.isNotBlank()) toStationSpinner.setSelection(stationNames.indexOf(existing.toStation).coerceAtLeast(0))
            setTime(passYavka, existing.passYavka)
            setTime(passSdacha, existing.passSdacha)
            setTime(passOtpr, existing.passOtpravlenie)
            setTime(passPrib, existing.passPribytie)
            passTrainNumberInput.setText(existing.passTrainNumber)
        }

        val stationSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = recomputeDirection()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        fromStationSpinner.onItemSelectedListener = stationSelectedListener
        toStationSpinner.onItemSelectedListener = stationSelectedListener

        refreshDateText()
        refreshRouteTypeUi()
        refreshPassengerUi()
        refreshPassVehicleUi()
        recomputeDirection()
        setActive(0)

        findViewById<Button>(R.id.reDatePrev).setOnClickListener { shiftDate(-1) }
        findViewById<Button>(R.id.reDateNext).setOnClickListener { shiftDate(1) }
        findViewById<Button>(R.id.reDateToday).setOnClickListener {
            dateMillis = System.currentTimeMillis()
            refreshDateText()
        }

        findViewById<Button>(R.id.reRouteTypeToggle).setOnClickListener {
            byStations = !byStations
            refreshRouteTypeUi()
            recomputeDirection()
        }
        findViewById<Button>(R.id.rePassengerToggle).setOnClickListener {
            passengerLeg = !passengerLeg
            refreshPassengerUi()
        }
        findViewById<Button>(R.id.rePassVehicleToggle).setOnClickListener {
            passVehicle = if (passVehicle == RouteEntry.VEHICLE_TRAIN) RouteEntry.VEHICLE_CAR else RouteEntry.VEHICLE_TRAIN
            refreshPassVehicleUi()
        }

        val digitButtonIds = listOf(
            R.id.reKey0, R.id.reKey1, R.id.reKey2, R.id.reKey3, R.id.reKey4,
            R.id.reKey5, R.id.reKey6, R.id.reKey7, R.id.reKey8, R.id.reKey9
        )
        digitButtonIds.forEachIndexed { digit, id ->
            findViewById<Button>(id).setOnClickListener { appendToActive(digit.toString()) }
        }
        findViewById<Button>(R.id.reKeyUp).setOnClickListener { setActive(activeIndex - 1) }
        findViewById<Button>(R.id.reKeyDown).setOnClickListener { setActive(activeIndex + 1) }
        findViewById<Button>(R.id.reBackspaceButton).setOnClickListener {
            val input = currentInputs().getOrNull(activeIndex)?.view ?: return@setOnClickListener
            val (lo, hi) = selectionRange(input)
            if (hi > lo) {
                input.text.delete(lo, hi)
                input.setSelection(lo)
            } else if (lo > 0) {
                input.text.delete(lo - 1, lo)
                input.setSelection(lo - 1)
            }
        }
        findViewById<Button>(R.id.reClearButton).setOnClickListener {
            currentInputs().getOrNull(activeIndex)?.view?.text?.clear()
        }

        findViewById<Button>(R.id.reSaveButton).setOnClickListener { saveAndFinish() }
        findViewById<Button>(R.id.reDeleteButton).setOnClickListener {
            routeId?.let { RoutesStore.delete(this, it) }
            finish()
        }
        findViewById<Button>(R.id.reCloseButton).setOnClickListener { finish() }
    }

    /** Надувает row_time_field.xml в пустой контейнер-плейсхолдер и подписывает его. */
    private fun inflateTimeRow(containerId: Int, label: String): TimeField {
        val container = findViewById<LinearLayout>(containerId)
        val row = LayoutInflater.from(this).inflate(R.layout.row_time_field, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.timeFieldLabel).text = label
        return TimeField(
            row.findViewById(R.id.timeFieldHour),
            row.findViewById(R.id.timeFieldMinute)
        )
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

    private fun refreshDateText() {
        findViewById<TextView>(R.id.reDateText).text = dateFormat.format(dateMillis)
    }

    private fun shiftDate(days: Int) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = dateMillis
        cal.add(Calendar.DAY_OF_MONTH, days)
        dateMillis = cal.timeInMillis
        refreshDateText()
    }

    private fun refreshRouteTypeUi() {
        findViewById<Button>(R.id.reRouteTypeToggle).text = if (byStations) "По станциям" else "По километрам"
        findViewById<LinearLayout>(R.id.reStationsBlock).visibility = if (byStations) View.VISIBLE else View.GONE
        findViewById<LinearLayout>(R.id.reKmBlock).visibility = if (byStations) View.GONE else View.VISIBLE
        setActive(activeIndex)
    }

    private fun refreshPassengerUi() {
        findViewById<Button>(R.id.rePassengerToggle).text = if (passengerLeg) "Вкл" else "Выкл"
        findViewById<LinearLayout>(R.id.rePassengerBlock).visibility = if (passengerLeg) View.VISIBLE else View.GONE
        setActive(activeIndex)
    }

    private fun refreshPassVehicleUi() {
        findViewById<Button>(R.id.rePassVehicleToggle).text = passVehicle
        findViewById<LinearLayout>(R.id.rePassTrainNumberBlock).visibility =
            if (passVehicle == RouteEntry.VEHICLE_TRAIN) View.VISIBLE else View.GONE
        setActive(activeIndex)
    }

    /** Машинист: "чётно это уже само определяется" — считаем сами по "откуда"/"куда", без
     *  ручного переключателя (растут км — чётное, убывают — нечётное, как и
     *  DirectionSelection.picketsGrowing). */
    private fun recomputeDirection() {
        val (fromPos, toPos) = if (byStations) {
            val from = fromStationSpinner.selectedItem as? String
            val to = toStationSpinner.selectedItem as? String
            (from?.let { stationChainageM[it] }) to (to?.let { stationChainageM[it] })
        } else {
            fromKmInput.text.toString().toDoubleOrNull() to toKmInput.text.toString().toDoubleOrNull()
        }
        computedDirection = if (fromPos != null && toPos != null && toPos < fromPos) Direction.ODD else Direction.EVEN
        findViewById<TextView>(R.id.reDirectionText).text =
            "Направление: ${if (computedDirection == Direction.EVEN) "чётное" else "нечётное"}"
    }

    private fun currentInputs(): List<InputSpec> = allInputSpecs.filter { it.isVisible() }

    private fun selectionRange(input: EditText): Pair<Int, Int> {
        val len = input.text.length
        val start = input.selectionStart.coerceIn(0, len)
        val end = input.selectionEnd.coerceIn(0, len)
        return minOf(start, end) to maxOf(start, end)
    }

    private fun focusInput(view: EditText) {
        val index = currentInputs().indexOfFirst { it.view === view }
        if (index >= 0) setActive(index, moveCursorToEnd = false)
    }

    private fun setActive(index: Int, moveCursorToEnd: Boolean = true) {
        val inputs = currentInputs()
        if (inputs.isEmpty()) return
        activeIndex = index.coerceIn(0, inputs.lastIndex)
        val input = inputs[activeIndex].view
        input.requestFocus()
        if (moveCursorToEnd) {
            // post{} — та же причина, что в TrainParamsActivity.setActive: requestFocus() не
            // через касание пальцем может позже сам выделить весь текст поля, затирая нашу
            // позицию курсора, если её поставить раньше этого системного выделения.
            input.post { input.setSelection(input.text.length) }
        }
        refreshFieldBackgrounds()
    }

    private fun refreshFieldBackgrounds() {
        val inputs = currentInputs()
        inputs.forEachIndexed { i, spec ->
            spec.view.setBackgroundColor(if (i == activeIndex) 0x405AAADC else 0x00000000)
        }
    }

    private fun appendToActive(digit: String) {
        val inputs = currentInputs()
        if (inputs.isEmpty()) return
        activeIndex = activeIndex.coerceIn(0, inputs.lastIndex)
        val spec = inputs[activeIndex]
        val (lo, hi) = selectionRange(spec.view)
        spec.view.text.replace(lo, hi, digit)
        spec.view.setSelection((lo + digit.length).coerceAtMost(spec.view.text.length))
        if (spec.view.text.length >= spec.maxLength && activeIndex < inputs.lastIndex) {
            setActive(activeIndex + 1)
        }
    }

    private fun saveAndFinish() {
        val entry = RouteEntry(
            id = routeId ?: System.currentTimeMillis(),
            dateMillis = dateMillis,
            yavka = timeString(yavka),
            priemkaStart = timeString(priemkaStart),
            priemkaEnd = timeString(priemkaEnd),
            kpVyhod = timeString(kpVyhod),
            kpZahod = timeString(kpZahod),
            sdachaStart = timeString(sdachaStart),
            sdachaEnd = timeString(sdachaEnd),
            sdachaFinal = timeString(sdachaFinal),
            byStations = byStations,
            fromStation = (fromStationSpinner.selectedItem as? String) ?: "",
            toStation = (toStationSpinner.selectedItem as? String) ?: "",
            fromKm = fromKmInput.text.toString(),
            toKm = toKmInput.text.toString(),
            direction = computedDirection,
            passengerLeg = passengerLeg,
            passYavka = timeString(passYavka),
            passSdacha = timeString(passSdacha),
            passOtpravlenie = timeString(passOtpr),
            passPribytie = timeString(passPrib),
            passVehicle = passVehicle,
            passTrainNumber = passTrainNumberInput.text.toString()
        )
        RoutesStore.save(this, entry)
        finish()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }
}
