package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.EnergyCheck
import ru.traindriver.routes.route.EnergyMeter
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore

/**
 * Вкладка "Электроэнергия" — см. doc-комментарий в activity_route_energy.xml и в
 * RouteEntry.kt. По 4 счётчика тяги и 4 счётчика рекуперации, "принято"/"сдано" у каждого.
 */
class RouteEnergyActivity : KeypadEntryActivity() {

    private class MeterRow(val name: String, val traction: Boolean, val prinyato: EditText, val sdano: EditText, val note: TextView) {
        fun meter() = EnergyMeter(prinyato.text.toString(), sdano.text.toString())
    }

    private lateinit var rows: List<MeterRow>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_energy)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        rows = (1..4).map { addRow(R.id.reeTractionContainer, "\"Тяга\" $it", true, draft.tractionMeters.getOrNull(it - 1)) } +
            (1..4).map { addRow(R.id.reeRegenContainer, "\"Рекуп\" $it", false, draft.regenMeters.getOrNull(it - 1)) }
        rows.forEach { refreshNote(it) }
        refreshTotal()
        bindKeypad(rows.flatMap { listOf(InputSpec(it.prinyato, MAX_DIGITS), InputSpec(it.sdano, MAX_DIGITS)) })

        findViewById<Button>(R.id.reeDoneButton).setOnClickListener { finishWithCheck() }
        autosave { current -> current.copy(tractionMeters = meters(traction = true), regenMeters = meters(traction = false)) }
    }

    private fun meters(traction: Boolean) = rows.filter { it.traction == traction }.map { it.meter() }

    private fun addRow(containerId: Int, name: String, traction: Boolean, saved: EnergyMeter?): MeterRow {
        val container = findViewById<LinearLayout>(containerId)
        val root = LayoutInflater.from(this).inflate(R.layout.row_energy_meter, container, false)
        container.addView(root)
        root.findViewById<TextView>(R.id.meterLabel).text = name
        val row = MeterRow(name, traction, root.findViewById(R.id.meterPrinyato), root.findViewById(R.id.meterSdano), root.findViewById(R.id.meterNote))
        for ((field, value) in listOf(row.prinyato to saved?.prinyato, row.sdano to saved?.sdano)) {
            field.setText(value ?: "")
            field.doAfterTextChanged {
                refreshNote(row)
                refreshTotal()
            }
            field.setOnFocusChangeListener { _, _ -> refreshNote(row) }
        }
        return row
    }

    private fun refreshNote(row: MeterRow) {
        val meter = row.meter()
        // Пока показание набирают, оно короче принятого и потому "меньше" — это ещё не ошибка.
        val typing = (row.sdano.isFocused || row.prinyato.isFocused) && meter.sdano.length < meter.prinyato.length
        val text = if (typing) "" else EnergyCheck.note(meter, row.traction)
        row.note.text = text
        row.note.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        row.note.setTextColor(
            when {
                meter.isWrong -> 0xFFFF6B6B.toInt()
                row.traction && meter.difference == 0L -> 0xFFFFC857.toInt()
                else -> 0xFF999999.toInt()
            }
        )
    }

    private fun refreshTotal() {
        findViewById<TextView>(R.id.reeTotalText).text =
            "Итого: ${EnergyCheck.total(meters(traction = true), meters(traction = false)) ?: "—"}"
    }

    private fun finishWithCheck() {
        val wrong = rows.filter { it.meter().isWrong }
        if (wrong.isEmpty()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Счётчики не бьются")
            .setMessage(wrong.joinToString("\n") { "${it.name}: сдано ${it.sdano.text} меньше, чем принято ${it.prinyato.text}" })
            .setPositiveButton("Исправить") { _, _ -> wrong.first().sdano.requestFocus() }
            .setNegativeButton("Оставить так") { _, _ -> finish() }
            .show()
    }

    private companion object {
        /** С запасом: сейчас показания до 8 цифр, на будущих электровозах будет 9-10. */
        const val MAX_DIGITS = 12
    }
}
