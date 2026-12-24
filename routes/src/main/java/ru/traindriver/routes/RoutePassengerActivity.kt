package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.PassengerTrip
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/** Раздел 3 "Следование пассажиром": за поездку следований может быть несколько. */
class RoutePassengerActivity : KeypadEntryActivity() {

    private class TripRow(
        val root: View, val routeNumber: EditText, val yavka: TimeField, val sdacha: TimeField, val trainNumber: EditText,
        val departure: TimeField, val arrival: TimeField, val from: StationButton, val to: StationButton, var vehicle: String
    ) {
        fun trip() = PassengerTrip(
            routeNumber.text.toString(), yavka.value, sdacha.value, vehicle, trainNumber.text.toString(),
            departure.value, arrival.value, from.value, to.value
        )
    }

    private val rows = mutableListOf<TripRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_passenger)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        draft.passengerTrips.ifEmpty { listOf(PassengerTrip()) }.forEach { addRow(it) }
        refreshRows()

        findViewById<Button>(R.id.rpaAddButton).setOnClickListener {
            addRow(PassengerTrip())
            refreshRows()
        }
        findViewById<Button>(R.id.rpaDoneButton).setOnClickListener { finish() }
        autosave { current -> current.copy(passengerTrips = rows.map { it.trip() }.filterNot { it.isEmpty() }) }
    }

    private fun addRow(saved: PassengerTrip) {
        val container = findViewById<LinearLayout>(R.id.rpaTripsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_passenger, container, false)
        container.addView(root)
        val crewTimes = root.findViewById<LinearLayout>(R.id.paCrewTimes)
        val tripTimes = root.findViewById<LinearLayout>(R.id.paTripTimes)
        val row = TripRow(
            root,
            root.findViewById<EditText>(R.id.paRouteNumber).apply { setText(saved.routeNumber) },
            timeRow(crewTimes, "Явка", saved.yavka),
            timeRow(crewTimes, "Сдача", saved.sdacha),
            root.findViewById<EditText>(R.id.paTrainNumber).apply { setText(saved.trainNumber) },
            timeRow(tripTimes, "Отправление", saved.departure),
            timeRow(tripTimes, "Прибытие", saved.arrival),
            StationButton(root.findViewById(R.id.paFromButton), "Откуда", saved.from),
            StationButton(root.findViewById(R.id.paToButton), "Куда", saved.to),
            saved.vehicle
        )
        val vehicleButton = root.findViewById<Button>(R.id.paVehicleButton)
        fun refreshVehicle() {
            vehicleButton.text = row.vehicle
            root.findViewById<View>(R.id.paTrainNumberBlock).visibility = if (row.vehicle == RouteEntry.VEHICLE_TRAIN) View.VISIBLE else View.GONE
            refreshKeypadTargets()
        }
        vehicleButton.setOnClickListener {
            row.vehicle = if (row.vehicle == RouteEntry.VEHICLE_TRAIN) RouteEntry.VEHICLE_CAR else RouteEntry.VEHICLE_TRAIN
            refreshVehicle()
        }
        refreshVehicle()
        root.findViewById<Button>(R.id.paRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            refreshRows()
        }
        rows.add(row)
    }

    private fun refreshRows() {
        rows.forEachIndexed { index, row -> row.root.findViewById<TextView>(R.id.paTitle).text = "СЛЕДОВАНИЕ ${index + 1}" }
        bindKeypad(rows.flatMap { row ->
            listOf(InputSpec(row.routeNumber, 10)) + row.yavka.specs() + row.sdacha.specs() +
                InputSpec(row.trainNumber, 5) { row.vehicle == RouteEntry.VEHICLE_TRAIN } +
                row.departure.specs() + row.arrival.specs()
        })
    }

    private fun timeRow(container: ViewGroup, label: String, saved: String): TimeField {
        val row = LayoutInflater.from(this).inflate(R.layout.row_time_field, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.timeFieldLabel).text = label
        return TimeField(row, R.id.timeFieldHour, R.id.timeFieldMinute).apply { value = saved }
    }
}
