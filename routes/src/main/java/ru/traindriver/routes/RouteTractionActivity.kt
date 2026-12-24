package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.TractionLeg
import ru.traindriver.routes.route.TractionLocomotive

/** Раздел 6: двойная тяга, толкач, подталкивание. У каждого следования свой участок и свои
 *  локомотивы — в пути они могут меняться. */
class RouteTractionActivity : KeypadEntryActivity() {

    private class LocomotiveRow(val series: ChoiceButton, val number: EditText)
    private class LegRow(
        val kind: ChoiceButton, val from: StationButton, val to: StationButton,
        val locomotives: MutableList<LocomotiveRow> = mutableListOf()
    ) {
        fun leg() = TractionLeg(
            kind.value, from.value, to.value,
            locomotives.map { TractionLocomotive(it.series.value, it.number.text.toString()) }.filter { it != TractionLocomotive() }
        )
    }

    private val rows = mutableListOf<LegRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_traction)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        draft.tractionLegs.forEach { addRow(it) }
        rebindKeypad()

        findViewById<Button>(R.id.rtAddButton).setOnClickListener {
            addRow(TractionLeg(kind = ""))
            rebindKeypad()
        }
        findViewById<Button>(R.id.rtDoneButton).setOnClickListener { finish() }
        autosave { current -> current.copy(tractionLegs = rows.map { it.leg() }.filter { it != TractionLeg(kind = "") }) }
    }

    private fun addRow(saved: TractionLeg) {
        val container = findViewById<LinearLayout>(R.id.rtContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_traction_leg, container, false)
        container.addView(root)
        val row = LegRow(
            ChoiceButton(root.findViewById(R.id.tlKindButton), ChoiceList.TRACTION_KINDS, saved.kind, "Вид следования"),
            StationButton(root.findViewById(R.id.tlFromButton), "От станции", saved.from),
            StationButton(root.findViewById(R.id.tlToButton), "До станции", saved.to)
        )
        val locomotives = root.findViewById<LinearLayout>(R.id.tlLocomotivesContainer)
        saved.locomotives.ifEmpty { listOf(TractionLocomotive()) }.forEach { addLocomotive(locomotives, row, it) }
        root.findViewById<Button>(R.id.tlAddLocomotiveButton).setOnClickListener {
            addLocomotive(locomotives, row, TractionLocomotive())
            rebindKeypad()
        }
        root.findViewById<Button>(R.id.tlRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            rebindKeypad()
        }
        rows.add(row)
    }

    private fun addLocomotive(container: LinearLayout, leg: LegRow, saved: TractionLocomotive) {
        val root = LayoutInflater.from(this).inflate(R.layout.row_traction_locomotive, container, false)
        container.addView(root)
        val number = root.findViewById<EditText>(R.id.tlocNumber).apply { setText(saved.number) }
        val row = LocomotiveRow(ChoiceButton(root.findViewById(R.id.tlocSeriesButton), ChoiceList.SERIES, saved.series, "Серия", next = number), number)
        root.findViewById<Button>(R.id.tlocRemoveButton).setOnClickListener {
            container.removeView(root)
            leg.locomotives.remove(row)
            rebindKeypad()
        }
        leg.locomotives.add(row)
    }

    private fun rebindKeypad() = bindKeypad(rows.flatMap { it.locomotives }.map { InputSpec(it.number, 5) })
}
