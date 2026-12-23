package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ru.traindriver.routes.route.EnergyMeter
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore

/**
 * Вкладка "Электроэнергия" — см. doc-комментарий в activity_route_energy.xml и в
 * RouteEntry.kt. По 4 счётчика тяги и 4 счётчика рекуперации, "принято"/"сдано" у каждого.
 */
class RouteEnergyActivity : KeypadEntryActivity() {

    private data class MeterFields(val prinyato: EditText, val sdano: EditText)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_energy)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

        val tractionFields = (1..4).map { i ->
            inflateMeterRow(R.id.reeTractionContainer, "\"Тяга\" $i") to draft.tractionMeters.getOrElse(i - 1) { EnergyMeter() }
        }
        val regenFields = (1..4).map { i ->
            inflateMeterRow(R.id.reeRegenContainer, "\"Рекуп\" $i") to draft.regenMeters.getOrElse(i - 1) { EnergyMeter() }
        }
        for ((fields, saved) in tractionFields + regenFields) {
            fields.prinyato.setText(saved.prinyato)
            fields.sdano.setText(saved.sdano)
        }

        val allInputs = (tractionFields + regenFields).flatMap { (fields, _) ->
            listOf(InputSpec(fields.prinyato, 8), InputSpec(fields.sdano, 8))
        }
        bindKeypad(allInputs)

        findViewById<Button>(R.id.reeDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                tractionMeters = tractionFields.map { (fields, _) -> EnergyMeter(fields.prinyato.text.toString(), fields.sdano.text.toString()) },
                regenMeters = regenFields.map { (fields, _) -> EnergyMeter(fields.prinyato.text.toString(), fields.sdano.text.toString()) }
            )
        }
    }

    private fun inflateMeterRow(containerId: Int, label: String): MeterFields {
        val container = findViewById<LinearLayout>(containerId)
        val row = LayoutInflater.from(this).inflate(R.layout.row_energy_meter, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.meterLabel).text = label
        return MeterFields(row.findViewById(R.id.meterPrinyato), row.findViewById(R.id.meterSdano))
    }
}
