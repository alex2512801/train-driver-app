package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.Maneuver
import ru.traindriver.routes.route.ManeuverMove
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.WorkTime

/** Раздел 7 "Маневровая работа": по каждой станции — начало, окончание, сколько получилось и
 *  полурейсы ("114 путь → за М146"). И станций, и полурейсов сколько нужно. */
class RouteManeuversActivity : KeypadEntryActivity() {

    private class MoveRow(val from: EditText, val kindButton: Button, val to: EditText) {
        var kind = ""
            set(value) {
                field = value
                kindButton.text = "$value ▾"
            }

        fun move() = ManeuverMove(from.text.toString().trim(), kind, to.text.toString().trim())
    }

    private class Row(val station: StationButton, val start: TimeField, val end: TimeField, val total: TextView, val route: TextView, val movesContainer: LinearLayout) {
        val moves = mutableListOf<MoveRow>()

        fun maneuver() = Maneuver(start.value, end.value, station.value, moves.map { it.move() }.filter { !it.isBlank() })
    }

    private val rows = mutableListOf<Row>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_maneuvers)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        draft.maneuvers.ifEmpty { listOf(Maneuver()) }.forEach { addRow(it) }
        refreshRows()

        findViewById<Button>(R.id.rmAddButton).setOnClickListener {
            addRow(Maneuver())
            refreshRows()
        }
        findViewById<Button>(R.id.rmDoneButton).setOnClickListener { finish() }
        autosave { current -> current.copy(maneuvers = rows.map { it.maneuver() }.filter { it != Maneuver() }) }
    }

    private fun addRow(saved: Maneuver) {
        val container = findViewById<LinearLayout>(R.id.rmContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_maneuver, container, false)
        container.addView(root)
        val row = Row(
            StationButton(root.findViewById(R.id.manStationButton), "Станция манёвров", saved.station),
            TimeField(root, R.id.manStartHour, R.id.manStartMinute).apply { value = saved.start },
            TimeField(root, R.id.manEndHour, R.id.manEndMinute).apply { value = saved.end },
            root.findViewById(R.id.manTotalText),
            root.findViewById(R.id.manRouteText),
            root.findViewById(R.id.manMovesContainer)
        )
        for (field in listOf(row.start.hour, row.start.minute, row.end.hour, row.end.minute)) field.doAfterTextChanged { refreshTotals() }
        saved.moves.ifEmpty { listOf(ManeuverMove()) }.forEach { addMove(row, it) }
        root.findViewById<Button>(R.id.manAddMoveButton).setOnClickListener {
            // Следующий полурейс начинается там, где закончился предыдущий.
            val added = addMove(row, ManeuverMove(from = row.moves.lastOrNull()?.move()?.to ?: ""))
            (if (added.from.text.isEmpty()) added.from else added.to).requestFocus()
        }
        root.findViewById<Button>(R.id.manRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            refreshRows()
        }
        rows.add(row)
    }

    private fun addMove(row: Row, saved: ManeuverMove): MoveRow {
        val root = LayoutInflater.from(this).inflate(R.layout.row_maneuver_move, row.movesContainer, false)
        row.movesContainer.addView(root)
        val move = MoveRow(root.findViewById(R.id.mmFrom), root.findViewById(R.id.mmKindButton), root.findViewById(R.id.mmTo))
        move.kind = saved.kind.ifBlank { ManeuverMove.KINDS.first() }
        move.from.setText(saved.from)
        move.to.setText(saved.to)
        for (field in listOf(move.from, move.to)) {
            field.showSoftInputOnFocus = false
            field.doAfterTextChanged { refreshRoute(row) }
        }
        move.kindButton.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Куда следуем")
                .setItems(arrayOf("за сигнал", "до сигнала", "на путь")) { _, which ->
                    move.kind = ManeuverMove.KINDS[which]
                    move.to.requestFocus()
                }
                .show()
        }

        fun current() = when {
            move.from.isFocused -> move.from
            move.to.isFocused -> move.to
            move.from.text.isEmpty() -> move.from
            else -> move.to
        }
        fun type(field: EditText, text: String) {
            field.setText(text)
            field.requestFocus()
            field.setSelection(field.text.length)
        }
        root.findViewById<Button>(R.id.mmTrack).setOnClickListener {
            val field = current()
            type(field, "${field.text.trim()} путь ".trimStart())
            // "114", "путь" — и сразу дальше, в поле "куда".
            if (field === move.from && move.to.text.isEmpty()) move.to.requestFocus()
        }
        for ((id, letter) in listOf(R.id.mmM to "М", R.id.mmN to "Н", R.id.mmCh to "Ч")) {
            root.findViewById<Button>(id).setOnClickListener { current().let { type(it, "${it.text}$letter") } }
        }
        root.findViewById<Button>(R.id.mmLetters).setOnClickListener {
            val field = current()
            field.requestFocus()
            getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
        }
        root.findViewById<Button>(R.id.mmRemoveButton).setOnClickListener {
            row.movesContainer.removeView(root)
            row.moves.remove(move)
            refreshRoute(row)
        }
        row.moves.add(move)
        refreshRoute(row)
        return move
    }

    /** Маршрут одной строкой — таким он попадёт в распечатку. */
    private fun refreshRoute(row: Row) {
        row.route.text = row.maneuver().routes().joinToString("\n")
        row.route.visibility = if (row.route.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun refreshRows() {
        bindKeypad(rows.flatMap { it.start.specs() + it.end.specs() })
        refreshTotals()
    }

    private fun refreshTotals() {
        for (row in rows) row.total.text = "Итог: ${row.maneuver().minutes()?.let { WorkTime.formatIdle(it) } ?: "—"}"
        val total = rows.mapNotNull { it.maneuver().minutes() }
        findViewById<TextView>(R.id.rmTotalText).text = if (total.size > 1) "Всего: ${WorkTime.formatIdle(total.sum())}" else ""
    }
}
