package ru.traindriver.routes

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import ru.traindriver.routes.route.BrakeTest
import ru.traindriver.routes.route.DensityTable
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.TractionLeg

/**
 * Вкладка "Справка" — пятая вкладка "Нового маршрута" (см. doc-комментарий в
 * activity_route_entry.xml и в RouteEntry.kt). Машинист попросил одним блоком: следование
 * сплоткой/толкачом/двойной тягой (список локомотивов — участков может быть сколько угодно),
 * приказы и примечания (список), требуемые ручные оси, горный/равнинный расчёт ТБ, плотность
 * поезда (во II табл./факт., в IV расч./факт.), проба тормозов (список), % автоведения, ДОК/
 * расшифровка.
 *
 * Расчёт ТБ подтверждён машинистом ("0,8 равнины, 1,6 горный, 0,3 равнинный, 0,6 горный") —
 * см. RouteEntry.brakeCalc(). Таблица плотности (DensityTable) — из настоящего файла машиниста
 * (лист "Данные"), поиск по серии электровоза + числу осей.
 */
class RouteSpravkaActivity : KeypadEntryActivity() {

    private data class TractionRow(
        val root: View,
        val kindSpinner: Spinner,
        val from: EditText,
        val to: EditText,
        val seriesSpinner: Spinner,
        val number: EditText
    )

    private data class OrderRow(val root: View, val text: EditText)
    private data class BrakeTestRow(val root: View, val hour: EditText, val minute: EditText, val speed: EditText)

    private val tractionRows = mutableListOf<TractionRow>()
    private val orderRows = mutableListOf<OrderRow>()
    private val brakeTestRows = mutableListOf<BrakeTestRow>()

    private var terrainProfile = RouteEntry.TERRAIN_PLAIN
    private lateinit var handBrakeAxlesInput: EditText
    private lateinit var densityFact2Input: EditText
    private lateinit var densityFact4Input: EditText
    private lateinit var autopilotInput: EditText
    private lateinit var dokInput: EditText

    private val kindOptions = listOf(TractionLeg.KIND_SPLOTKA, TractionLeg.KIND_TOLKACH, TractionLeg.KIND_DOUBLE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_spravka)

        val draft = RouteDraftStore.draft ?: run { finish(); return }

        handBrakeAxlesInput = findViewById<EditText>(R.id.rsHandBrakeAxlesInput).apply { setText(draft.requiredHandBrakeAxles) }
        densityFact2Input = findViewById<EditText>(R.id.rsDensityFact2Input).apply { setText(draft.densityFact2) }
        densityFact4Input = findViewById<EditText>(R.id.rsDensityFact4Input).apply { setText(draft.densityFact4) }
        autopilotInput = findViewById<EditText>(R.id.rsAutopilotInput).apply { setText(draft.autopilotPercent) }
        dokInput = findViewById<EditText>(R.id.rsDokInput).apply { setText(draft.dokDecoding) }

        terrainProfile = draft.terrainProfile
        for (leg in draft.tractionLegs) addTractionRow(leg)
        for (order in draft.orders) addOrderRow(order)
        for (test in draft.brakeTests) addBrakeTestRow(test)

        findViewById<Button>(R.id.rsAddTractionButton).setOnClickListener {
            addTractionRow(TractionLeg())
            rebindKeypad()
        }
        findViewById<Button>(R.id.rsAddOrderButton).setOnClickListener {
            addOrderRow("")
            rebindKeypad()
        }
        findViewById<Button>(R.id.rsAddBrakeTestButton).setOnClickListener {
            addBrakeTestRow(BrakeTest())
            rebindKeypad()
        }

        refreshTerrainUi()
        findViewById<Button>(R.id.rsTerrainToggle).setOnClickListener {
            terrainProfile = if (terrainProfile == RouteEntry.TERRAIN_PLAIN) RouteEntry.TERRAIN_MOUNTAIN else RouteEntry.TERRAIN_PLAIN
            refreshTerrainUi()
        }

        val densityWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshDensityUi()
        }
        densityFact2Input.addTextChangedListener(densityWatcher)
        densityFact4Input.addTextChangedListener(densityWatcher)
        refreshDensityText(draft)
        refreshDensityUi()

        rebindKeypad()

        findViewById<Button>(R.id.rsDoneButton).setOnClickListener {
            RouteDraftStore.draft = draft.copy(
                tractionLegs = tractionRows.map { row ->
                    TractionLeg(
                        kind = (row.kindSpinner.selectedItem as? String) ?: TractionLeg.KIND_SPLOTKA,
                        from = row.from.text.toString(),
                        to = row.to.text.toString(),
                        series = (row.seriesSpinner.selectedItem as? String) ?: "",
                        number = row.number.text.toString()
                    )
                },
                orders = orderRows.map { it.text.text.toString() },
                requiredHandBrakeAxles = handBrakeAxlesInput.text.toString(),
                terrainProfile = terrainProfile,
                densityTableValue = densityTableLookup(draft)?.toString() ?: "",
                densityFact2 = densityFact2Input.text.toString(),
                densityFact4 = densityFact4Input.text.toString(),
                brakeTests = brakeTestRows.map { row ->
                    BrakeTest(time = timeString(row.hour, row.minute), speed = row.speed.text.toString())
                },
                autopilotPercent = autopilotInput.text.toString(),
                dokDecoding = dokInput.text.toString()
            )
            finish()
        }
    }

    private fun addTractionRow(saved: TractionLeg) {
        val container = findViewById<LinearLayout>(R.id.rsTractionContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_traction_leg, container, false)
        container.addView(root)
        val kindSpinner = root.findViewById<Spinner>(R.id.tlKindSpinner)
        kindSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, kindOptions)
        kindSpinner.setSelection(kindOptions.indexOf(saved.kind).coerceAtLeast(0))
        val from = root.findViewById<EditText>(R.id.tlFrom).apply { setText(saved.from) }
        val to = root.findViewById<EditText>(R.id.tlTo).apply { setText(saved.to) }
        val seriesSpinner = root.findViewById<Spinner>(R.id.tlSeriesSpinner)
        seriesSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, LocomotiveTable.SERIES)
        seriesSpinner.setSelection(LocomotiveTable.SERIES.indexOf(saved.series).coerceAtLeast(0))
        val number = root.findViewById<EditText>(R.id.tlNumber).apply { setText(saved.number) }
        val row = TractionRow(root, kindSpinner, from, to, seriesSpinner, number)
        root.findViewById<Button>(R.id.tlRemoveButton).setOnClickListener {
            container.removeView(root)
            tractionRows.remove(row)
            rebindKeypad()
        }
        tractionRows.add(row)
    }

    private fun addOrderRow(saved: String) {
        val container = findViewById<LinearLayout>(R.id.rsOrdersContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_order, container, false)
        container.addView(root)
        val text = root.findViewById<EditText>(R.id.orderText).apply { setText(saved) }
        val row = OrderRow(root, text)
        root.findViewById<Button>(R.id.orderRemoveButton).setOnClickListener {
            container.removeView(root)
            orderRows.remove(row)
        }
        orderRows.add(row)
    }

    private fun addBrakeTestRow(saved: BrakeTest) {
        val container = findViewById<LinearLayout>(R.id.rsBrakeTestsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_brake_test, container, false)
        container.addView(root)
        val hour = root.findViewById<EditText>(R.id.btHour)
        val minute = root.findViewById<EditText>(R.id.btMinute)
        val speed = root.findViewById<EditText>(R.id.btSpeed).apply { setText(saved.speed) }
        val parts = saved.time.split(":")
        hour.setText(parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "")
        minute.setText(parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "")
        val row = BrakeTestRow(root, hour, minute, speed)
        root.findViewById<Button>(R.id.btRemoveButton).setOnClickListener {
            container.removeView(root)
            brakeTestRows.remove(row)
            rebindKeypad()
        }
        brakeTestRows.add(row)
    }

    private fun refreshTerrainUi() {
        findViewById<Button>(R.id.rsTerrainToggle).text = terrainProfile
        val draft = RouteDraftStore.draft ?: return
        val calc = draft.copy(terrainProfile = terrainProfile).brakeCalc()
        findViewById<TextView>(R.id.rsBrakeCalcText).text = if (calc != null) {
            val (weight, percent, result) = calc
            "Расчёт ТБ: %s Х %s ÷ 100 = %s".format(trimNum(weight), trimNum(percent), trimNum(result))
        } else {
            "Расчёт ТБ: — (нет веса/осей из «Приёмки»)"
        }
    }

    private fun trimNum(value: Double): String {
        val rounded = Math.round(value * 10) / 10.0
        return if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString()
    }

    /** "Во II табл." — машинист подтвердил: берётся из таблицы по серии электровоза и числу
     *  осей (уже введены на "Приёмке"), не вводится вручную. */
    private fun densityTableLookup(draft: RouteEntry): Int? {
        val axles = draft.axles.toIntOrNull() ?: return null
        return DensityTable.lookup(draft.locoSeries, axles)
    }

    private fun refreshDensityText(draft: RouteEntry) {
        val value = densityTableLookup(draft)
        findViewById<TextView>(R.id.rsDensityTableText).text = value?.toString() ?: "—"
    }

    /** "В IV расч." = "во II факт." × 0,9 (машинист: "не должно отличаться более чем на 10% в
     *  сторону уменьшения, если 80, то не менее 72") — и подсветка, если "в IV факт." ниже. */
    private fun refreshDensityUi() {
        val fact2 = densityFact2Input.text.toString().toDoubleOrNull()
        val calc4 = fact2?.let { it * 0.9 }
        findViewById<TextView>(R.id.rsDensityCalc4Text).text = calc4?.let { trimNum(it) } ?: "—"
        val fact4 = densityFact4Input.text.toString().toDoubleOrNull()
        val warningText = findViewById<TextView>(R.id.rsDensityWarningText)
        warningText.visibility = if (calc4 != null && fact4 != null && fact4 < calc4) View.VISIBLE else View.GONE
    }

    private fun rebindKeypad() {
        val specs = mutableListOf(
            InputSpec(handBrakeAxlesInput, 3),
            InputSpec(densityFact2Input, 4),
            InputSpec(densityFact4Input, 4),
            InputSpec(autopilotInput, 3)
        )
        for (row in tractionRows) specs.add(InputSpec(row.number, 5))
        for (row in brakeTestRows) {
            specs.add(InputSpec(row.hour, 2))
            specs.add(InputSpec(row.minute, 2))
            specs.add(InputSpec(row.speed, 3))
        }
        bindKeypad(specs)
    }

    private fun timeString(hourField: EditText, minuteField: EditText): String {
        val h = hourField.text.toString()
        val m = minuteField.text.toString()
        if (h.isBlank() && m.isBlank()) return ""
        val hh = (h.toIntOrNull() ?: 0).coerceIn(0, 23)
        val mm = (m.toIntOrNull() ?: 0).coerceIn(0, 59)
        return "%02d:%02d".format(hh, mm)
    }
}
