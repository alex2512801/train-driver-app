package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.BrakeShoeCategories
import ru.traindriver.routes.route.BrakeShoeRow
import ru.traindriver.routes.route.DensityTable
import ru.traindriver.routes.route.EnergyNorm
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.compositions
import ru.traindriver.routes.route.differenceFrom

/** Раздел 8 "Справка ВУ-45": таблица нажатия колодок (вводятся только оси), требуемое нажатие,
 *  плотность, ручные оси и расчёт ТБ. Вес, оси и серия берутся из раздела 1. */
class RouteBrakesActivity : KeypadEntryActivity() {

    private class ShoeRow(val label: EditText, val coefficient: EditText, val axles: EditText, val force: TextView, val wagons: TextView) {
        fun shoe() = BrakeShoeRow(label.text.toString().trim(), coefficient.text.toString().replace(',', '.'), axles.text.toString())
    }

    private val rows = mutableListOf<ShoeRow>()
    /** Поезд, чья справка показана, см. [compositions]. */
    private lateinit var draft: RouteEntry
    private var train = 0
    private var shownShoes: List<BrakeShoeRow> = emptyList()
    private lateinit var fact2: EditText
    private lateinit var fact4: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_brakes)
        val saved = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        fact2 = findViewById(R.id.rbDensityFact2)
        fact4 = findViewById(R.id.rbDensityFact4)
        fact2.doAfterTextChanged { refreshDensity() }
        fact4.doAfterTextChanged { refreshDensity() }
        show(saved, 0)
        findViewById<Button>(R.id.rbDoneButton).setOnClickListener { finish() }
        autosave { collect(it) }
    }

    /** Введённое на экране — в справку показанного состава; остальные не меняются. */
    private fun collect(entry: RouteEntry): RouteEntry {
        val density2 = fact2.text.toString()
        val density4 = fact4.text.toString()
        val shoes = shoes()
        if (train == 0) return entry.copy(brakeShoeRows = shoes, densityFact2 = density2, densityFact4 = density4)
        return entry.copy(trainChanges = entry.trainChanges.mapIndexed { i, change ->
            if (i != train - 1) return@mapIndexed change
            // Пока оси те же, что скопированы, справка так и остаётся копией прежней.
            val own = if (change.brakeShoeRows == null && shoes == shownShoes) null else shoes
            change.copy(brakeShoeRows = own, densityFact2 = density2, densityFact4 = density4)
        })
    }

    /** Показывает справку на состав [index]: 0 — с каким поехали, дальше — после каждого изменения. */
    private fun show(entry: RouteEntry, index: Int) {
        train = index
        val trains = entry.compositions()
        draft = trains[index]
        rows.clear()
        findViewById<LinearLayout>(R.id.rbShoeContainer).removeAllViews()
        val own = draft.brakeShoeRows.toMutableList()
        for (row in BrakeShoeCategories.DEFAULT) {
            val saved = own.firstOrNull { it.label == row.label && it.coefficient == row.coefficient }
            own.remove(saved)
            addRow(saved ?: row, editable = false)
        }
        own.forEach { addRow(it, editable = true) }
        repeat(EMPTY_ROWS - own.size) { addRow(BrakeShoeRow(), editable = true) }
        shownShoes = shoes()
        fact2.setText(draft.densityFact2)
        fact4.setText(draft.densityFact4)
        refreshShoes()
        refreshDensity()
        refreshFromTrain()
        showTrains(entry, trains)
        bindKeypad(rows.flatMap { listOf(InputSpec(it.coefficient, 4, decimal = true) { it.coefficient.isEnabled }, InputSpec(it.axles, 3)) } + InputSpec(fact2, 4) + InputSpec(fact4, 4))
    }

    /** Вкладки составов: "Карымская | Дарасун". Если состав не менялся, их нет. */
    private fun showTrains(entry: RouteEntry, trains: List<RouteEntry>) {
        val changed = trains.size > 1
        findViewById<View>(R.id.rbTrainTabs).visibility = if (changed) View.VISIBLE else View.GONE
        val info = findViewById<TextView>(R.id.rbTrainText)
        info.visibility = if (changed) View.VISIBLE else View.GONE
        if (!changed) return
        val start = LineStations.label(if (entry.byStations) entry.fromStation else entry.fromKm).ifBlank { "Отправление" }
        val tabs = findViewById<LinearLayout>(R.id.rbTrainTabsRow)
        tabs.removeAllViews()
        (listOf(start) + entry.trainChanges.mapIndexed { i, change -> LineStations.label(change.place).ifBlank { "Изменение ${i + 1}" } }).forEachIndexed { i, name ->
            tabs.addView(Button(this, null, 0, R.style.HeaderToggleButton).apply {
                text = name
                isAllCaps = false
                tag = "train $i"
                if (i == train) {
                    setBackgroundColor(getColor(R.color.mark))
                    setTextColor(getColor(R.color.on_mark))
                }
                setOnClickListener {
                    if (i == train) return@setOnClickListener
                    val current = RouteDraftStore.draft ?: return@setOnClickListener
                    val kept = collect(current)
                    RouteDraftStore.update(this@RouteBrakesActivity, kept)
                    show(kept, i)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)).apply { marginEnd = dp(8) })
        }
        val difference = if (train == 0) "" else draft.differenceFrom(trains[train - 1])
        val copied = train > 0 && entry.trainChanges[train - 1].brakeShoeRows == null
        info.text = listOf(
            "Брутто ${draft.bruttoT.ifBlank { "—" }} т, осей ${draft.axles.ifBlank { "—" }}",
            if (difference.isEmpty()) "" else "Изменилось: $difference",
            if (copied) "Оси скопированы из прежней справки — исправьте те, что изменились." else ""
        ).filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun shoes(): List<BrakeShoeRow> = rows.map { it.shoe() }.filter { it != BrakeShoeRow() }

    private fun addRow(saved: BrakeShoeRow, editable: Boolean) {
        val container = findViewById<LinearLayout>(R.id.rbShoeContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_brake_shoe, container, false)
        container.addView(root)
        val row = ShoeRow(
            root.findViewById<EditText>(R.id.bsLabel).apply { setText(saved.label) },
            root.findViewById<EditText>(R.id.bsCoefficient).apply { setText(saved.coefficient.replace('.', ',')) },
            root.findViewById<EditText>(R.id.bsAxles).apply { setText(saved.axles) },
            root.findViewById(R.id.bsForce), root.findViewById(R.id.bsWagons)
        )
        for (field in listOf(row.label, row.coefficient)) if (!editable) field.isEnabled = false
        row.axles.doAfterTextChanged { refreshShoes() }
        row.coefficient.doAfterTextChanged { refreshShoes() }
        rows.add(row)
    }

    private fun refreshShoes() {
        for (row in rows) {
            val shoe = row.shoe()
            val axles = shoe.axles.toDoubleOrNull()
            val coefficient = shoe.coefficientValue()
            row.force.text = if (axles != null && coefficient != null) trimNum(axles * coefficient) else ""
            row.wagons.text = axles?.let { trimNum(it / 4) } ?: ""
        }
        val entry = draft.copy(brakeShoeRows = shoes())
        val totals = entry.brakeShoeTotals()
        text(R.id.rbTotalAxles, trimNum(totals.totalAxles))
        text(R.id.rbTotalForce, trimNum(totals.totalForce))
        text(R.id.rbTotalWagons, trimNum(totals.totalWagons))
        refreshCheck(totals.axlesMismatch)
        refreshLongTrain(totals.totalAxles)
        refreshRequired(entry)
    }

    /** Сходятся ли оси таблицы с осями поезда из раздела 1. */
    private fun refreshCheck(mismatch: Double?) {
        val check = findViewById<TextView>(R.id.rbCheck)
        check.text = when {
            mismatch == null -> "?"
            mismatch == 0.0 -> "Ок!"
            mismatch > 0 -> "Откл. вагоны?!"
            else -> "Лишние"
        }
        check.setTextColor(if (mismatch == 0.0) getColor(R.color.good) else getColor(R.color.warning))
        val difference = when {
            mismatch == null -> "Впишите количество осей в разделе 1"
            mismatch > 0 -> "Не хватает осей: ${trimNum(mismatch)} (вагонов ${trimNum(mismatch / 4)})"
            mismatch < 0 -> "Лишних осей: ${trimNum(-mismatch)} (вагонов ${trimNum(-mismatch / 4)})"
            else -> null
        }
        val note = findViewById<TextView>(R.id.rbNoteText)
        note.text = difference
        note.visibility = if (difference == null) View.GONE else View.VISIBLE
    }

    /** В поезде от 350 осей: сколько осей должно быть включено самое меньшее и хватает ли их в справке. */
    private fun refreshLongTrain(brakedAxles: Double) {
        val minimum = draft.brakedAxlesInLongTrain()
        val lines = findViewById<TextView>(R.id.rbLongTrainText)
        val warning = findViewById<TextView>(R.id.rbLongTrainWarning)
        warning.visibility = View.GONE
        if (minimum == null) {
            lines.text = if (draft.axles.isBlank()) "Впишите количество осей в разделе 1" else "Осей ${draft.axles} — меньше 350, проверка не нужна"
            return
        }
        val off = draft.axles.toInt() - minimum
        lines.text = "Всего осей: ${draft.axles}\nВключённых не меньше: $minimum\nВыключить можно не больше: $off (вагонов ${off / 4})"
        if (brakedAxles == 0.0) return
        warning.visibility = View.VISIBLE
        val enough = brakedAxles >= minimum
        warning.text = if (enough) "В справке включено ${trimNum(brakedAxles)} — хватает"
            else "В справке включено ${trimNum(brakedAxles)} — МАЛО, нужно ещё ${trimNum(minimum - brakedAxles)}"
        warning.setTextColor(if (enough) getColor(R.color.good) else getColor(R.color.bad))
    }

    private fun refreshRequired(entry: RouteEntry) {
        val container = findViewById<LinearLayout>(R.id.rbRequiredContainer)
        container.removeAllViews()
        val forces = entry.requiredForces()
        if (forces.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "Впишите вес брутто и оси в разделе 1"
                setTextColor(getColor(R.color.text_label))
            })
            return
        }
        // По две ступени в строке: 0,55 и 0,31; 0,44 и 0,3 и так далее.
        val half = forces.size / 2
        for (i in 0 until half) {
            val line = LinearLayout(this)
            for (required in listOf(forces[i], forces[i + half])) {
                line.addView(requiredCell(EnergyNorm.number(required.coefficient), required.marked), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2f))
                line.addView(requiredCell(trimNum(required.force), required.marked), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 3f))
            }
            container.addView(line)
        }
    }

    private fun requiredCell(value: String, marked: Boolean) = TextView(this, null, 0, R.style.BrakeTableCell).apply {
        text = value
        if (marked) {
            setBackgroundColor(getColor(R.color.mark))
            setTextColor(getColor(R.color.on_mark))
        }
    }

    private fun refreshDensity() {
        val required = fact2.text.toString().toDoubleOrNull()?.let { it / 100 * 90 }
        text(R.id.rbDensityCalc4, required?.let { trimNum(it) } ?: "—")
        val actual = fact4.text.toString().toDoubleOrNull()
        findViewById<View>(R.id.rbDensityWarning).visibility = if (required != null && actual != null && actual < required) View.VISIBLE else View.GONE
    }

    private fun refreshFromTrain() {
        text(R.id.rbDensityTable, draft.axles.toIntOrNull()?.let { DensityTable.lookup(draft.locoSeries, it) }?.toString() ?: "—")
        text(R.id.rbReservoir, LocomotiveTable.RESERVOIR_LITRES[draft.locoSeries]?.let { "$it л" } ?: "—")
        text(R.id.rbHandPlain, draft.requiredHandAxles(mountain = false)?.let { EnergyNorm.number(it, 1) } ?: "—")
        text(R.id.rbHandMountain, draft.requiredHandAxles(mountain = true)?.let { EnergyNorm.number(it, 1) } ?: "—")
        val plain = draft.brakeCalc(mountain = false)
        val mountain = draft.brakeCalc(mountain = true)
        text(R.id.rbBrakeCalcText, if (plain == null || mountain == null) "Впишите вес брутто и оси в разделе 1" else "Равнинный: $plain\nГорный: $mountain")
    }

    private fun text(id: Int, value: String) {
        findViewById<TextView>(id).text = value
    }

    private fun trimNum(value: Double): String {
        val rounded = Math.round(value * 100) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString().replace('.', ',')
    }

    private companion object {
        /** Пустых строк в таблице маршрутного листа. */
        const val EMPTY_ROWS = 6
    }
}
