package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.Maneuver
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.WorkTime

/** Раздел 7 "Маневровая работа": начало, окончание и сколько получилось; строк сколько нужно. */
class RouteManeuversActivity : KeypadEntryActivity() {

    private class Row(val start: TimeField, val end: TimeField, val total: TextView) {
        fun maneuver() = Maneuver(start.value, end.value)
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
            TimeField(root, R.id.manStartHour, R.id.manStartMinute).apply { value = saved.start },
            TimeField(root, R.id.manEndHour, R.id.manEndMinute).apply { value = saved.end },
            root.findViewById(R.id.manTotalText)
        )
        for (field in listOf(row.start.hour, row.start.minute, row.end.hour, row.end.minute)) field.doAfterTextChanged { refreshTotals() }
        root.findViewById<Button>(R.id.manRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            refreshRows()
        }
        rows.add(row)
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
