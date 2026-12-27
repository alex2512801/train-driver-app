package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.core.widget.doOnTextChanged
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.SpeedRestriction

/** Вкладка "Ограничения скорости". Каждое ограничение прибавляет к норме электроэнергии. Заполняют
 *  подряд: место, скорость, следующая строка — курсор переходит сам. */
class RouteRestrictionsActivity : KeypadEntryActivity() {

    private class Row(val place: EditText, val speed: EditText)

    private val rows = mutableListOf<Row>()
    private lateinit var draft: RouteEntry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_restrictions)
        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        draft.speedRestrictions.forEach { addRow(it) }
        bindRows()
        if (rows.isEmpty()) goTo(emptyRow().place)

        findViewById<Button>(R.id.rrAddButton).setOnClickListener { goTo(emptyRow().place) }
        findViewById<Button>(R.id.rrDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(speedRestrictions = rows.map { SpeedRestriction(it.place.text.toString().trim(), it.speed.text.toString()) }
                .filter { it.place.isNotEmpty() || it.speed.isNotEmpty() })
        }
    }

    /** Пустая строка внизу; одной хватает. */
    private fun emptyRow(): Row = rows.lastOrNull()?.takeIf { it.place.text.isBlank() && it.speed.text.isEmpty() }
        ?: addRow(SpeedRestriction()).also { bindRows() }

    private fun bindRows() = bindKeypad(rows.map { InputSpec(it.speed, maxLength = SPEED_DIGITS) }, open = false)

    override fun fieldNextTo(field: EditText, step: Int): EditText? {
        val fields = rows.flatMap { listOf(it.place, it.speed) }
        val index = fields.indexOf(field)
        if (index == fields.lastIndex && step > 0) return emptyRow().place
        return fields.getOrNull(index + step)
    }

    private fun addRow(saved: SpeedRestriction): Row {
        val container = findViewById<LinearLayout>(R.id.rrContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_restriction, container, false)
        container.addView(root)
        val station = root.findViewById<TextView>(R.id.restrictionStation)
        val place = root.findViewById<EditText>(R.id.restrictionPlace).apply {
            setText(saved.place)
            useKeypadFor(this, stations = true)
            chain(this)
            doAfterTextChanged { showStation(station, it.toString()) }
            doOnTextChanged { text, _, _, added -> if (added > 0 && LineStations.isComplete(text.toString())) goOn(this) }
        }
        showStation(station, saved.place)
        val row = Row(place, root.findViewById<EditText>(R.id.restrictionSpeed).apply { setText(saved.speed) })
        root.findViewById<Button>(R.id.restrictionRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            bindRows()
        }
        rows.add(row)
        return row
    }

    /** Для километра — за какой он станцией по ходу поезда. */
    private fun showStation(view: TextView, place: String) {
        val km = place.trim().toIntOrNull()
        val even = draft.isEven()
        val name = if (km != null && even != null) LineStations.stationBehind(km, even, draft.lineBranch()) else null
        view.text = name?.let { "за станцией $it" }
        view.visibility = if (name == null) View.GONE else View.VISIBLE
    }

    private companion object {
        const val SPEED_DIGITS = 2
    }
}
