package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import ru.traindriver.routes.route.BrakePlace
import ru.traindriver.routes.route.BrakePlaceStore
import ru.traindriver.routes.route.BrakeTest
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore

/** "Пробы тормозов". */
class RouteSpravkaActivity : KeypadEntryActivity() {

    private class BrakeTestRow(val km: EditText, val pk: EditText, val speed: EditText) {
        fun test() = BrakeTest(km.text.toString(), pk.text.toString(), speed.text.toString())
    }

    private val rows = mutableListOf<BrakeTestRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_spravka)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        draft.brakeTests.forEach { addRow(it) }
        rebindKeypad()

        findViewById<Button>(R.id.rsAddBrakeTestButton).setOnClickListener {
            addRow(if (rows.isEmpty()) BrakePlace.first(BrakePlaceStore.load(this), draft)?.test() ?: BrakeTest() else BrakeTest())
            rebindKeypad()
        }
        findViewById<Button>(R.id.rsDoneButton).setOnClickListener { finish() }
        autosave { current -> current.copy(brakeTests = rows.map { it.test() }) }
    }

    private fun addRow(saved: BrakeTest) {
        val container = findViewById<LinearLayout>(R.id.rsBrakeTestsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_brake_test, container, false)
        container.addView(root)
        fun field(id: Int, value: String) = root.findViewById<EditText>(id).apply { setText(value) }
        val row = BrakeTestRow(field(R.id.btKm, saved.km), field(R.id.btPk, saved.pk), field(R.id.btSpeed, saved.speed))
        root.findViewById<Button>(R.id.btRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            rebindKeypad()
        }
        rows.add(row)
    }

    private fun rebindKeypad() =
        bindKeypad(rows.flatMap { listOf(InputSpec(it.km, 4), InputSpec(it.pk, 2), InputSpec(it.speed, 3)) })
}
