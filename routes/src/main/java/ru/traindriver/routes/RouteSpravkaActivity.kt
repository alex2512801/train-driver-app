package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.BrakePlace
import ru.traindriver.routes.route.BrakePlaceStore
import ru.traindriver.routes.route.BrakeTest
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/** "Пробы тормозов". */
class RouteSpravkaActivity : KeypadEntryActivity() {

    private class BrakeTestRow(val root: View, val km: EditText, val pk: EditText, val speed: EditText) {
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
        findViewById<Button>(R.id.rsFromListButton).setOnClickListener { chooseFromTable(draft) }
        findViewById<Button>(R.id.rsDoneButton).setOnClickListener { finish() }
        autosave { current -> current.copy(brakeTests = rows.map { it.test() }) }
    }

    /** Места проб по дороге — и вторая проба, и место для сдвоенного поезда. */
    private fun chooseFromTable(trip: RouteEntry) {
        val dialog = AlertDialog.Builder(this).setNegativeButton("Отмена", null)
        val places = BrakePlace.onTheWay(BrakePlaceStore.load(this), trip)
        if (places.isNullOrEmpty()) {
            dialog.setMessage(if (places == null) "Сначала укажите «Откуда» и «Куда» в общих данных." else "На этом пути в таблице мест нет. Добавить их можно в «Базе данных».").show()
            return
        }
        val names = places.map { listOf("${it.point}, ${it.speeds}", it.section).filter { part -> part.isNotEmpty() }.joinToString("\n") }
        dialog.setTitle("Где проба").setItems(names.toTypedArray()) { _, which ->
            val place = places[which]
            val speeds = place.choices()
            if (speeds.isEmpty()) add(place.test()) else AlertDialog.Builder(this).setTitle("Какая скорость")
                .setItems(speeds.map { it.first }.toTypedArray()) { _, speed -> add(place.test(speeds[speed].second)) }
                .setNegativeButton("Впишу сам") { _, _ -> add(place.test()) }.show()
        }.show()
    }

    /** Пустая строка и та же проба без скорости заменяются, а не остаются рядом. */
    private fun add(test: BrakeTest) {
        rows.filter { it.test().let { old -> old == BrakeTest() || old == test.copy(speed = "") } }.forEach { remove(it) }
        addRow(test)
        rebindKeypad()
    }

    private fun remove(row: BrakeTestRow) {
        findViewById<LinearLayout>(R.id.rsBrakeTestsContainer).removeView(row.root)
        rows.remove(row)
    }

    private fun addRow(saved: BrakeTest) {
        val container = findViewById<LinearLayout>(R.id.rsBrakeTestsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_brake_test, container, false)
        container.addView(root)
        fun field(id: Int, value: String) = root.findViewById<EditText>(id).apply { setText(value) }
        val row = BrakeTestRow(root, field(R.id.btKm, saved.km), field(R.id.btPk, saved.pk), field(R.id.btSpeed, saved.speed))
        root.findViewById<Button>(R.id.btRemoveButton).setOnClickListener {
            remove(row)
            rebindKeypad()
        }
        rows.add(row)
    }

    private fun rebindKeypad() =
        bindKeypad(rows.flatMap { listOf(InputSpec(it.km, 4), InputSpec(it.pk, 2), InputSpec(it.speed, 4, range = true)) })
}
