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
import ru.traindriver.routes.route.BrakeShoeCategories
import ru.traindriver.routes.route.BrakeShoeRow
import ru.traindriver.routes.route.BrakeTest
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.DensityTable
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.OrderItem
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.TractionLeg
import ru.traindriver.routes.route.TractionLocomotive

/**
 * Вкладка "Справка" — пятая вкладка "Нового маршрута" (см. doc-комментарий в
 * activity_route_entry.xml и в RouteEntry.kt).
 *
 * Следование сплоткой/толкачом/двойной тягой — ДВА независимых списка (машинист: "добавляем
 * локомотивы, и плюс можно ещё добавить вид следования"): участки (вид+от+до) и, внутри
 * каждого участка, свой список локомотивов (серия+№).
 *
 * Приказы — список (№ + на что), и у КАЖДОГО приказа свой список "кто дал/подтвердил"
 * (машинист поправил: примечание относится к конкретному приказу, не общий список — "могут
 * быть 2-3 человека, подтверждающие... следующий приказ — там уже дают другие").
 *
 * Расчёт ТБ подтверждён машинистом ("0,8 равнины, 1,6 горный, 0,3 равнинный, 0,6 горный") —
 * см. RouteEntry.brakeCalc(). "Нажатие колодок" — отдельная таблица по категориям вагонов
 * (машинист: "мне именно таблица нужна, чтобы я вводил, как у меня в таблице сделано") — см.
 * RouteEntry.brakeShoeCalc()/BrakeShoeCategories.
 */
class RouteSpravkaActivity : KeypadEntryActivity() {

    private data class LocomotiveRow(val root: View, val seriesSpinner: Spinner, val number: EditText)
    private data class TractionRow(
        val root: View,
        val kindSpinner: Spinner,
        val from: EditText,
        val to: EditText,
        val locomotivesContainer: LinearLayout,
        val locomotives: MutableList<LocomotiveRow>
    )

    private data class ConfirmerRow(val root: View, val name: EditText)
    private data class OrderRow(
        val root: View,
        val number: EditText,
        val subject: ChoiceButton,
        val confirmersContainer: LinearLayout,
        val confirmers: MutableList<ConfirmerRow>
    )
    private data class BrakeShoeUiRow(val root: View, val label: EditText, val coefficient: EditText, val axles: EditText, val computedText: TextView)
    private data class BrakeTestRow(val root: View, val km: EditText, val pk: EditText, val speed: EditText)

    private val tractionRows = mutableListOf<TractionRow>()
    private val orderRows = mutableListOf<OrderRow>()
    private val brakeShoeRows = mutableListOf<BrakeShoeUiRow>()
    private val brakeTestRows = mutableListOf<BrakeTestRow>()

    private var terrainProfile = RouteEntry.TERRAIN_PLAIN
    private lateinit var handBrakeAxlesInput: EditText
    private lateinit var densityFact2Input: EditText
    private lateinit var densityFact4Input: EditText
    private lateinit var autopilotInput: EditText
    private lateinit var dokInput: EditText

    private val kindOptions = listOf(TractionLeg.KIND_SPLOTKA, TractionLeg.KIND_PERESYLKA, TractionLeg.KIND_TOLKACH, TractionLeg.KIND_DOUBLE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_spravka)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        handBrakeAxlesInput = findViewById<EditText>(R.id.rsHandBrakeAxlesInput).apply { setText(draft.requiredHandBrakeAxles) }
        densityFact2Input = findViewById<EditText>(R.id.rsDensityFact2Input).apply { setText(draft.densityFact2) }
        densityFact4Input = findViewById<EditText>(R.id.rsDensityFact4Input).apply { setText(draft.densityFact4) }
        autopilotInput = findViewById<EditText>(R.id.rsAutopilotInput).apply { setText(draft.autopilotPercent) }
        dokInput = findViewById<EditText>(R.id.rsDokInput).apply { setText(draft.dokDecoding) }

        terrainProfile = draft.terrainProfile
        for (leg in draft.tractionLegs) addTractionRow(leg)
        for (order in draft.orders) addOrderRow(order)
        val initialBrakeShoeRows = draft.brakeShoeRows.ifEmpty { BrakeShoeCategories.DEFAULT }
        for (row in initialBrakeShoeRows) addBrakeShoeRow(row)
        for (test in draft.brakeTests) addBrakeTestRow(test)

        findViewById<Button>(R.id.rsAddTractionButton).setOnClickListener {
            addTractionRow(TractionLeg())
            rebindKeypad()
        }
        findViewById<Button>(R.id.rsAddOrderButton).setOnClickListener {
            addOrderRow(OrderItem())
            rebindKeypad()
        }
        findViewById<Button>(R.id.rsAddBrakeShoeButton).setOnClickListener {
            addBrakeShoeRow(BrakeShoeRow())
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
        refreshBrakeShoeTotals(draft)

        rebindKeypad()

        findViewById<Button>(R.id.rsDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                tractionLegs = tractionRows.map { row ->
                    TractionLeg(
                        kind = (row.kindSpinner.selectedItem as? String) ?: TractionLeg.KIND_SPLOTKA,
                        from = row.from.text.toString(),
                        to = row.to.text.toString(),
                        locomotives = row.locomotives.map { loco ->
                            TractionLocomotive(
                                series = LocomotiveTable.selectedSeries(loco.seriesSpinner.selectedItem),
                                number = loco.number.text.toString()
                            )
                        }
                    )
                },
                orders = orderRows.map { row ->
                    OrderItem(
                        number = row.number.text.toString(),
                        subject = row.subject.value,
                        confirmers = row.confirmers.map { it.name.text.toString() }
                    )
                },
                requiredHandBrakeAxles = handBrakeAxlesInput.text.toString(),
                terrainProfile = terrainProfile,
                densityTableValue = densityTableLookup(draft)?.toString() ?: "",
                densityFact2 = densityFact2Input.text.toString(),
                densityFact4 = densityFact4Input.text.toString(),
                brakeShoeRows = brakeShoeRows.map { row ->
                    BrakeShoeRow(row.label.text.toString(), row.coefficient.text.toString(), row.axles.text.toString())
                },
                brakeTests = brakeTestRows.map { row ->
                    BrakeTest(km = row.km.text.toString(), pk = row.pk.text.toString(), speed = row.speed.text.toString())
                },
                autopilotPercent = autopilotInput.text.toString(),
                dokDecoding = dokInput.text.toString()
            )
        }
    }

    // --- Сплотка/толкач/двойная тяга ---

    private fun addTractionRow(saved: TractionLeg) {
        val container = findViewById<LinearLayout>(R.id.rsTractionContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_traction_leg, container, false)
        container.addView(root)
        val kindSpinner = root.findViewById<Spinner>(R.id.tlKindSpinner)
        kindSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, kindOptions)
        kindSpinner.setSelection(kindOptions.indexOf(saved.kind).coerceAtLeast(0))
        val from = root.findViewById<EditText>(R.id.tlFrom).apply { setText(saved.from) }
        val to = root.findViewById<EditText>(R.id.tlTo).apply { setText(saved.to) }
        val locomotivesContainer = root.findViewById<LinearLayout>(R.id.tlLocomotivesContainer)
        val row = TractionRow(root, kindSpinner, from, to, locomotivesContainer, mutableListOf())
        for (loco in saved.locomotives) addLocomotiveRow(row, loco)
        root.findViewById<Button>(R.id.tlAddLocomotiveButton).setOnClickListener {
            addLocomotiveRow(row, TractionLocomotive())
            rebindKeypad()
        }
        root.findViewById<Button>(R.id.tlRemoveButton).setOnClickListener {
            container.removeView(root)
            tractionRows.remove(row)
            rebindKeypad()
        }
        tractionRows.add(row)
    }

    private fun addLocomotiveRow(leg: TractionRow, saved: TractionLocomotive) {
        val root = LayoutInflater.from(this).inflate(R.layout.row_traction_locomotive, leg.locomotivesContainer, false)
        leg.locomotivesContainer.addView(root)
        val seriesSpinner = root.findViewById<Spinner>(R.id.tlocSeriesSpinner)
        seriesSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf(LocomotiveTable.NOT_SELECTED) + LocomotiveTable.SERIES)
        seriesSpinner.setSelection(LocomotiveTable.SERIES.indexOf(saved.series) + 1)
        val number = root.findViewById<EditText>(R.id.tlocNumber).apply { setText(saved.number) }
        val locoRow = LocomotiveRow(root, seriesSpinner, number)
        root.findViewById<Button>(R.id.tlocRemoveButton).setOnClickListener {
            leg.locomotivesContainer.removeView(root)
            leg.locomotives.remove(locoRow)
            rebindKeypad()
        }
        leg.locomotives.add(locoRow)
    }

    // --- Приказы (каждый — свой список "кто дал/подтвердил") ---

    private fun addOrderRow(saved: OrderItem) {
        val container = findViewById<LinearLayout>(R.id.rsOrdersContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_order, container, false)
        container.addView(root)
        val number = root.findViewById<EditText>(R.id.orderNumber).apply { setText(saved.number) }
        val subject = ChoiceButton(root.findViewById(R.id.orderSubject), ChoiceList.ORDER_SUBJECTS, saved.subject, "На что приказ")
        val confirmersContainer = root.findViewById<LinearLayout>(R.id.orderConfirmersContainer)
        val row = OrderRow(root, number, subject, confirmersContainer, mutableListOf())
        for (name in saved.confirmers) addConfirmerRow(row, name)
        root.findViewById<Button>(R.id.orderAddConfirmerButton).setOnClickListener {
            addConfirmerRow(row, "")
        }
        root.findViewById<Button>(R.id.orderRemoveButton).setOnClickListener {
            container.removeView(root)
            orderRows.remove(row)
        }
        orderRows.add(row)
    }

    private fun addConfirmerRow(order: OrderRow, saved: String) {
        val root = LayoutInflater.from(this).inflate(R.layout.row_order_confirmer, order.confirmersContainer, false)
        order.confirmersContainer.addView(root)
        val name = root.findViewById<EditText>(R.id.ocName).apply { setText(saved) }
        val confirmerRow = ConfirmerRow(root, name)
        root.findViewById<Button>(R.id.ocRemoveButton).setOnClickListener {
            order.confirmersContainer.removeView(root)
            order.confirmers.remove(confirmerRow)
        }
        order.confirmers.add(confirmerRow)
    }

    // --- Нажатие колодок ---

    private fun addBrakeShoeRow(saved: BrakeShoeRow) {
        val container = findViewById<LinearLayout>(R.id.rsBrakeShoeContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_brake_shoe, container, false)
        container.addView(root)
        val label = root.findViewById<EditText>(R.id.bsLabel).apply { setText(saved.label) }
        val coefficient = root.findViewById<EditText>(R.id.bsCoefficient).apply { setText(saved.coefficient) }
        val axles = root.findViewById<EditText>(R.id.bsAxles).apply { setText(saved.axles) }
        val computedText = root.findViewById<TextView>(R.id.bsComputedText)
        val row = BrakeShoeUiRow(root, label, coefficient, axles, computedText)
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateBrakeShoeRowText(row)
                RouteDraftStore.draft?.let { refreshBrakeShoeTotals(it) }
            }
        }
        coefficient.addTextChangedListener(watcher)
        axles.addTextChangedListener(watcher)
        updateBrakeShoeRowText(row)
        root.findViewById<Button>(R.id.bsRemoveButton).setOnClickListener {
            container.removeView(root)
            brakeShoeRows.remove(row)
            rebindKeypad()
            RouteDraftStore.draft?.let { refreshBrakeShoeTotals(it) }
        }
        brakeShoeRows.add(row)
    }

    private fun updateBrakeShoeRowText(row: BrakeShoeUiRow) {
        val coeff = row.coefficient.text.toString().toDoubleOrNull()
        val axlesCount = row.axles.text.toString().toDoubleOrNull()
        row.computedText.text = if (coeff != null && axlesCount != null) {
            "Нажатие: %s   Вагонов: %s".format(trimNum(axlesCount * coeff), trimNum(axlesCount / 4.0))
        } else {
            "Нажатие: —   Вагонов: —"
        }
    }

    /** Итог по "нажатию колодок" — сумма осей/нажатия/вагонов по всем категориям + проверка
     *  против общего числа осей поезда (с "Приёмки") — машинист: "все подтягивается от веса и
     *  поезда", см. RouteEntry.brakeShoeTotals(). */
    private fun refreshBrakeShoeTotals(draft: RouteEntry) {
        val snapshot = draft.copy(brakeShoeRows = brakeShoeRows.map {
            BrakeShoeRow(it.label.text.toString(), it.coefficient.text.toString(), it.axles.text.toString())
        })
        val totals = snapshot.brakeShoeTotals()
        findViewById<TextView>(R.id.rsBrakeShoeTotalsText).text =
            "Итого: оси %s, нажатие %s, вагонов %s".format(trimNum(totals.totalAxles), trimNum(totals.totalForce), trimNum(totals.totalWagons))
        val checkText = findViewById<TextView>(R.id.rsBrakeShoeCheckText)
        val mismatch = totals.axlesMismatch
        checkText.text = when {
            mismatch == null -> "Впиши «Оси» на «Приёмке», чтобы свериться."
            mismatch == 0.0 -> "Ок! Оси совпадают с «Приёмкой»."
            mismatch > 0.0 -> "Не хватает категорий: ещё ${trimNum(mismatch)} осей."
            else -> "Лишние: ${trimNum(-mismatch)} осей сверх «Приёмки»."
        }
    }

    // --- Проба тормозов ---

    private fun addBrakeTestRow(saved: BrakeTest) {
        val container = findViewById<LinearLayout>(R.id.rsBrakeTestsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_brake_test, container, false)
        container.addView(root)
        val km = root.findViewById<EditText>(R.id.btKm).apply { setText(saved.km) }
        val pk = root.findViewById<EditText>(R.id.btPk).apply { setText(saved.pk) }
        val speed = root.findViewById<EditText>(R.id.btSpeed).apply { setText(saved.speed) }
        val row = BrakeTestRow(root, km, pk, speed)
        root.findViewById<Button>(R.id.btRemoveButton).setOnClickListener {
            container.removeView(root)
            brakeTestRows.remove(row)
            rebindKeypad()
        }
        brakeTestRows.add(row)
    }

    // --- Горный/равнинный, плотность ---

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
        val rounded = Math.round(value * 100) / 100.0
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
        for (leg in tractionRows) {
            for (loco in leg.locomotives) specs.add(InputSpec(loco.number, 5))
        }
        for (row in brakeShoeRows) specs.add(InputSpec(row.axles, 4))
        for (row in brakeTestRows) {
            specs.add(InputSpec(row.km, 4))
            specs.add(InputSpec(row.pk, 2))
            specs.add(InputSpec(row.speed, 3))
        }
        bindKeypad(specs)
    }
}
