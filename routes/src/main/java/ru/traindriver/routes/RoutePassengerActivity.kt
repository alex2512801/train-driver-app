package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/**
 * Вкладка "Следование пассажиром" — см. doc-комментарий в activity_route_passenger.xml и в
 * RouteEntry.kt.
 */
class RoutePassengerActivity : KeypadEntryActivity() {

    private data class TimeField(val hour: EditText, val minute: EditText)

    private var enabled = false
    private var vehicle = RouteEntry.VEHICLE_TRAIN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_passenger)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        enabled = draft.passengerLeg
        vehicle = draft.passVehicle

        val yavka = inflateTimeRow(R.id.rpaYavkaRow, "Явка")
        val sdacha = inflateTimeRow(R.id.rpaSdachaRow, "Сдача")
        val otpr = inflateTimeRow(R.id.rpaOtprRow, "Отправление")
        val prib = inflateTimeRow(R.id.rpaPribRow, "Прибытие")
        setTime(yavka, draft.passYavka)
        setTime(sdacha, draft.passSdacha)
        setTime(otpr, draft.passOtpravlenie)
        setTime(prib, draft.passPribytie)

        val trainNumberInput = findViewById<EditText>(R.id.rpaTrainNumberInput)
        trainNumberInput.setText(draft.passTrainNumber)

        bindKeypad(listOf(
            InputSpec(yavka.hour, 2, 23), InputSpec(yavka.minute, 2, 59),
            InputSpec(sdacha.hour, 2, 23), InputSpec(sdacha.minute, 2, 59),
            InputSpec(otpr.hour, 2, 23), InputSpec(otpr.minute, 2, 59),
            InputSpec(prib.hour, 2, 23), InputSpec(prib.minute, 2, 59),
            InputSpec(trainNumberInput, 5) { vehicle == RouteEntry.VEHICLE_TRAIN }
        ))

        findViewById<Button>(R.id.rpaEnabledToggle).setOnClickListener {
            enabled = !enabled
            refreshEnabledUi()
        }
        findViewById<Button>(R.id.rpaVehicleToggle).setOnClickListener {
            vehicle = if (vehicle == RouteEntry.VEHICLE_TRAIN) RouteEntry.VEHICLE_CAR else RouteEntry.VEHICLE_TRAIN
            refreshVehicleUi()
        }
        refreshEnabledUi()
        refreshVehicleUi()

        findViewById<Button>(R.id.rpaDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                passengerLeg = enabled,
                passYavka = timeString(yavka),
                passSdacha = timeString(sdacha),
                passOtpravlenie = timeString(otpr),
                passPribytie = timeString(prib),
                passVehicle = vehicle,
                passTrainNumber = trainNumberInput.text.toString()
            )
        }
    }

    private fun refreshEnabledUi() {
        findViewById<Button>(R.id.rpaEnabledToggle).text = if (enabled) "Вкл" else "Выкл"
        findViewById<LinearLayout>(R.id.rpaFieldsBlock).visibility = if (enabled) View.VISIBLE else View.GONE
        refreshKeypadTargets()
    }

    private fun refreshVehicleUi() {
        findViewById<Button>(R.id.rpaVehicleToggle).text = vehicle
        findViewById<LinearLayout>(R.id.rpaTrainNumberBlock).visibility =
            if (vehicle == RouteEntry.VEHICLE_TRAIN) View.VISIBLE else View.GONE
        refreshKeypadTargets()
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
