package ru.traindriver.app

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import ru.traindriver.app.route.KeypadEntryActivity
import ru.traindriver.app.route.LocomotiveTable
import ru.traindriver.app.route.RouteDraftStore

/**
 * Вкладка "Приёмка" — см. doc-комментарий в activity_route_priemka.xml и в RouteEntry.kt.
 * Читает/дописывает RouteDraftStore.draft (черновик живёт, пока открыт "Новый маршрут" —
 * записывается в RoutesStore только кнопкой "Сохранить" на хабе, RouteEntryActivity).
 */
class RoutePriemkaActivity : KeypadEntryActivity() {

    private data class TimeField(val hour: EditText, val minute: EditText)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_priemka)

        val draft = RouteDraftStore.draft ?: run { finish(); return }

        val yavka = inflateTimeRow(R.id.rpYavkaRow, "Явка")
        val priemkaStart = inflateTimeRow(R.id.rpPriemkaStartRow, "Начало приёмки эл-за")
        val priemkaEnd = inflateTimeRow(R.id.rpPriemkaEndRow, "Окончание приёмки эл-за")
        val kpVyhod = inflateTimeRow(R.id.rpKpVyhodRow, "Выход КП")

        val locoNumberInput = findViewById<EditText>(R.id.rpLocoNumberInput)
        val bruttoInput = findViewById<EditText>(R.id.rpBruttoInput)
        val nettoInput = findViewById<EditText>(R.id.rpNettoInput)
        val axlesInput = findViewById<EditText>(R.id.rpAxlesInput)
        val condLengthInput = findViewById<EditText>(R.id.rpCondLengthInput)
        val seriesSpinner = findViewById<Spinner>(R.id.rpSeriesSpinner)

        val seriesNames = LocomotiveTable.SERIES.keys.toList()
        seriesSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, seriesNames)

        setTime(yavka, draft.yavka)
        setTime(priemkaStart, draft.priemkaStart)
        setTime(priemkaEnd, draft.priemkaEnd)
        setTime(kpVyhod, draft.kpVyhod)
        locoNumberInput.setText(draft.locoNumber)
        bruttoInput.setText(draft.bruttoT)
        nettoInput.setText(draft.nettoT)
        axlesInput.setText(draft.axles)
        condLengthInput.setText(draft.condLength)
        if (draft.locoSeries.isNotBlank()) {
            seriesSpinner.setSelection(seriesNames.indexOf(draft.locoSeries).coerceAtLeast(0))
        }

        bindKeypad(listOf(
            InputSpec(yavka.hour, 2), InputSpec(yavka.minute, 2),
            InputSpec(priemkaStart.hour, 2), InputSpec(priemkaStart.minute, 2),
            InputSpec(priemkaEnd.hour, 2), InputSpec(priemkaEnd.minute, 2),
            InputSpec(kpVyhod.hour, 2), InputSpec(kpVyhod.minute, 2),
            InputSpec(locoNumberInput, 5),
            InputSpec(bruttoInput, 5),
            InputSpec(nettoInput, 5),
            InputSpec(axlesInput, 3),
            InputSpec(condLengthInput, 3)
        ))

        findViewById<Button>(R.id.rpDoneButton).setOnClickListener {
            RouteDraftStore.draft = draft.copy(
                yavka = timeString(yavka),
                priemkaStart = timeString(priemkaStart),
                priemkaEnd = timeString(priemkaEnd),
                kpVyhod = timeString(kpVyhod),
                locoNumber = locoNumberInput.text.toString(),
                locoSeries = (seriesSpinner.selectedItem as? String) ?: "",
                bruttoT = bruttoInput.text.toString(),
                nettoT = nettoInput.text.toString(),
                axles = axlesInput.text.toString(),
                condLength = condLengthInput.text.toString()
            )
            finish()
        }
    }

    private fun inflateTimeRow(containerId: Int, label: String): TimeField {
        val container = findViewById<LinearLayout>(containerId)
        val row = LayoutInflater.from(this).inflate(R.layout.row_time_field, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.timeFieldLabel).text = label
        return TimeField(row.findViewById(R.id.timeFieldHour), row.findViewById(R.id.timeFieldMinute))
    }

    private fun setTime(field: TimeField, saved: String) {
        val parts = saved.split(":")
        field.hour.setText(parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "")
        field.minute.setText(parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "")
    }

    private fun timeString(field: TimeField): String {
        val h = field.hour.text.toString()
        val m = field.minute.text.toString()
        if (h.isBlank() && m.isBlank()) return ""
        val hh = (h.toIntOrNull() ?: 0).coerceIn(0, 23)
        val mm = (m.toIntOrNull() ?: 0).coerceIn(0, 59)
        return "%02d:%02d".format(hh, mm)
    }
}
