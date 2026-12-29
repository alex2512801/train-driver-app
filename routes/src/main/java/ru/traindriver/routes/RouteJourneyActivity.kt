package ru.traindriver.routes

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.core.widget.doOnTextChanged
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.Stop
import ru.traindriver.routes.route.WorkTime

/**
 * Раздел 5 "Информация о следовании" — см. doc-комментарий в activity_route_journey.xml и в
 * RouteEntry.kt. Только список остановок (их число меняется, поэтому клавиатура
 * переподключается заново через [rebindKeypad] при каждом добавлении/удалении строки) — сам
 * маршрут и завершение поездки машинист попросил перенести на вкладку "Приёмка".
 */
class RouteJourneyActivity : KeypadEntryActivity() {

    private data class StopRow(
        val root: View,
        val place: EditText,
        val arrival: TimeField,
        val departure: TimeField,
        val idleText: TextView,
        val stationText: TextView,
        val note: EditText,
        val warning: EditText,
        val offRoute: View,
        val offRouteArrival: TimeField,
        val offRouteDeparture: TimeField,
        val printOffRoute: CheckBox,
        var sideTrack: Boolean,
        var comment: String,
        val printComment: CheckBox
    ) {
        fun stop() = Stop(
            place = place.text.toString().trim(), arrival = arrival.value, departure = departure.value,
            warning = warning.text.toString(),
            sideTrack = sideTrack, note = note.text.toString().trim(),
            offRouteArrival = offRouteArrival.value, offRouteDeparture = offRouteDeparture.value,
            printOffRoute = printOffRoute.isChecked, comment = comment,
            printComment = printComment.isChecked && comment.isNotEmpty()
        )
    }

    private val stopRows = mutableListOf<StopRow>()
    private lateinit var draft: RouteEntry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_journey)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }


        for (stop in draft.stops) addStopRow(stop)

        findViewById<Button>(R.id.rjAddStopButton).setOnClickListener {
            addStopRow(Stop())
            rebindKeypad()
            goTo(stopRows.last().place)
        }

        rebindKeypad()
        stopRows.firstOrNull()?.place?.takeIf { it.text.isBlank() }?.let { goTo(it) }

        findViewById<Button>(R.id.rjDoneButton).setOnClickListener { finish() }
        refreshStations()
        autosave { current -> current.copy(stops = stopRows.map { it.stop() }.filter { it != Stop() }) }
    }

    private fun addStopRow(saved: Stop) {
        val container = findViewById<LinearLayout>(R.id.rjStopsContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_stop, container, false)
        container.addView(root)
        val place = root.findViewById<EditText>(R.id.stopPlace).apply {
            setText(saved.place)
            useKeypadFor(this, stations = true)
            chain(this)
            doOnTextChanged { text, _, _, added -> if (added > 0 && LineStations.isComplete(text.toString())) goOn(this) }
        }
        val arrival = TimeField(root, R.id.stopArrivalHour, R.id.stopArrivalMinute).apply { value = saved.arrival }
        val departure = TimeField(root, R.id.stopDepartureHour, R.id.stopDepartureMinute).apply { value = saved.departure }
        val idleText = root.findViewById<TextView>(R.id.stopIdleText)
        val warning = root.findViewById<EditText>(R.id.stopWarning).apply { setText(saved.warning) }
        val note = root.findViewById<EditText>(R.id.stopNote).apply { setText(saved.note); useKeypadFor(this) }
        val row = StopRow(
            root, place, arrival, departure, idleText, root.findViewById(R.id.stopStationText), note, warning,
            root.findViewById(R.id.stopOffRouteRow),
            TimeField(root, R.id.stopOffArrivalHour, R.id.stopOffArrivalMinute).apply { value = saved.offRouteArrival },
            TimeField(root, R.id.stopOffDepartureHour, R.id.stopOffDepartureMinute).apply { value = saved.offRouteDeparture },
            root.findViewById<CheckBox>(R.id.stopPrintOffRoute).apply { isChecked = saved.printOffRoute },
            saved.sideTrack, saved.comment,
            root.findViewById<CheckBox>(R.id.stopPrintComment).apply { isChecked = saved.printComment }
        )
        val offRouteButton = root.findViewById<Button>(R.id.stopOffRouteButton)
        fun showOffRoute(show: Boolean) {
            row.offRoute.visibility = if (show) View.VISIBLE else View.GONE
            row.printOffRoute.visibility = row.offRoute.visibility
            offRouteButton.visibility = if (show) View.GONE else View.VISIBLE
        }
        showOffRoute(saved.offRouteArrival.isNotBlank() || saved.offRouteDeparture.isNotBlank())
        offRouteButton.setOnClickListener {
            showOffRoute(true)
            rebindKeypad()
        }
        val commentButton = root.findViewById<Button>(R.id.stopCommentButton)
        val commentText = root.findViewById<TextView>(R.id.stopComment)
        fun showComment() {
            commentText.text = row.comment
            commentText.visibility = if (row.comment.isEmpty()) View.GONE else View.VISIBLE
            row.printComment.visibility = commentText.visibility
            if (row.comment.isEmpty()) row.printComment.isChecked = false
            commentButton.visibility = if (row.comment.isEmpty()) View.VISIBLE else View.GONE
        }
        showComment()
        for (view in listOf(commentButton, commentText)) view.setOnClickListener {
            editComment(row) {
                row.comment = it
                showComment()
            }
        }
        place.doAfterTextChanged { refreshStations() }
        root.findViewById<Button>(R.id.stopStationButton).setOnClickListener {
            root.rootView.findFocus()?.clearFocus()
            StationPicker.show(this, "Станция", allowEntrySignal = true) { name ->
                place.setText(name)
            }
        }
        for ((id, words) in listOf(R.id.stopTrackButton to "путь", R.id.stopWrongTrackButton to "непр. путь")) {
            root.findViewById<Button>(id).setOnClickListener {
                note.setText("${note.text.trim()} $words ".trimStart())
                note.requestFocus()
                showDigits()
                note.setSelection(note.text.length)
            }
        }
        val sideButton = root.findViewById<Button>(R.id.stopSideTrackButton)
        fun refreshSide() {
            sideButton.text = if (row.sideTrack) "Боковой: да" else "Боковой: нет"
        }
        sideButton.setOnClickListener {
            row.sideTrack = !row.sideTrack
            refreshSide()
        }
        refreshSide()
        for (field in listOf(arrival.hour, arrival.minute, departure.hour, departure.minute)) {
            field.doAfterTextChanged { updateIdleText(row) }
        }
        updateIdleText(row)
        root.findViewById<Button>(R.id.stopRemoveButton).setOnClickListener {
            container.removeView(root)
            stopRows.remove(row)
            rebindKeypad()
            refreshStations()
        }
        stopRows.add(row)
    }

    /** Окно с комментарием: печатают на своей клавиатуре или диктуют. Стёрли весь текст — комментария нет. */
    private fun editComment(row: StopRow, onDone: (String) -> Unit) {
        val margin = (16 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            hint = "Напишите или нажмите 🎤 и продиктуйте"
            minLines = 2
            maxLines = 5
            setText(row.comment)
            setSelection(text.length)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(margin, 0, margin, 0) })
        }
        val place = row.place.text.toString().trim()
        val dialog = AlertDialog.Builder(this).setTitle("Комментарий" + if (place.isEmpty()) "" else ": ${LineStations.label(place)}").setView(content)
            .setPositiveButton("Готово") { _, _ -> onDone(input.text.toString().trim()) }
            .setNegativeButton("Отмена", null)
            .create()
        // Нажали мимо окна — продиктованное не пропадает.
        dialog.setCanceledOnTouchOutside(false)
        dialog.showWithLetters(content, input) {}
    }

    /** Простой считается сам — отправление минус прибытие. */
    private fun updateIdleText(row: StopRow) {
        row.idleText.text = "Простой: ${row.stop().idleMinutes()?.let { WorkTime.formatIdle(it) } ?: "—"}"
    }

    /** Километр и стоянка у входного относятся к станции, которую проехали перед ними. */
    private fun refreshStations() {
        val trip = draft.copy(stops = stopRows.map { it.stop() })
        for (row in stopRows) {
            val text = stationNote(row.stop().place, trip)
            row.stationText.text = text
            row.stationText.visibility = if (text == null) View.GONE else View.VISIBLE
        }
    }

    private fun stationNote(place: String, trip: RouteEntry): String? {
        val km = place.toIntOrNull()
        val finished = km != null && place.length == KM_DIGITS
        if (!finished && !LineStations.isEntrySignal(place)) return null
        val even = trip.isEven() ?: return "К станции: укажите откуда и куда в разделе 1"
        LineStations.previousStation(place, even, trip.lineBranch())?.let { return "К станции: $it" }
        return if (km != null && km > LineStations.KM_KARYMSKAYA && trip.lineBranch() == null) "К станции: выберите восток или юг в разделе 1" else null
    }

    private fun timesOf(row: StopRow) = row.arrival.specs() + row.departure.specs() +
        if (row.offRoute.visibility == View.VISIBLE) row.offRouteArrival.specs() + row.offRouteDeparture.specs() else emptyList()

    private fun rebindKeypad() = bindKeypad(stopRows.flatMap { timesOf(it) })

    /** Станция, прибытие, отправление, следующая станция. После последней появляется новая пустая. */
    override fun fieldNextTo(field: EditText, step: Int): EditText? {
        val row = stopRows.indexOfFirst { field === it.note || field === it.warning }
        // Путь и предупреждение стоят после времени.
        if (row >= 0) return if (step > 0) stationAfter(row) else timesOf(stopRows[row]).last().view
        val fields = stopRows.flatMap { listOf(it.place) + timesOf(it).map { spec -> spec.view } }
        val index = fields.indexOf(field)
        return if (index == fields.lastIndex && step > 0) stationAfter(stopRows.lastIndex) else fields.getOrNull(index + step)
    }

    private fun stationAfter(row: Int): EditText {
        if (row == stopRows.lastIndex && stopRows[row].stop() != Stop()) {
            addStopRow(Stop())
            rebindKeypad()
        }
        return stopRows.getOrElse(row + 1) { stopRows[row] }.place
    }

    private companion object {
        const val KM_DIGITS = 4
    }
}
