package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ru.traindriver.routes.route.IssuedDocument
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/** Раздел 9 "Доки в расшифровку": когда и на какой станции выданы справки ВУ-45 и
 *  предупреждения ДУ-61. Локомотив, вес и оси берутся из раздела 1. */
class RouteDocumentsActivity : KeypadEntryActivity() {

    private class Row(var dateMillis: Long, val time: TimeField, val station: StationButton) {
        fun document() = IssuedDocument(dateMillis, time.value, station.value)
    }

    private val certificates = mutableListOf<Row>()
    private val warnings = mutableListOf<Row>()
    private lateinit var draft: RouteEntry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_documents)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        val note = findViewById<EditText>(R.id.rdNoteInput).apply { setText(draft.dokDecoding) }
        findViewById<TextView>(R.id.rdTrainText).text = trainText()
        setUp(certificates, draft.brakeCertificates, R.id.rdCertificates, R.id.rdAddCertificate)
        setUp(warnings, draft.warningForms, R.id.rdWarnings, R.id.rdAddWarning)
        rebindKeypad()

        findViewById<Button>(R.id.rdDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(brakeCertificates = filled(certificates), warningForms = filled(warnings), dokDecoding = note.text.toString())
        }
    }

    /** Новая строка открывается с датой поездки; пока в ней ничего не поменяли, она не записывается. */
    private fun blank() = IssuedDocument(draft.dateMillis)

    private fun filled(rows: List<Row>) = rows.map { it.document() }.filter { it != blank() }

    private fun setUp(rows: MutableList<Row>, saved: List<IssuedDocument>, containerId: Int, addButtonId: Int) {
        val container = findViewById<LinearLayout>(containerId)
        saved.ifEmpty { listOf(blank()) }.forEach { addRow(rows, container, it) }
        findViewById<Button>(addButtonId).setOnClickListener {
            addRow(rows, container, blank())
            rebindKeypad()
        }
    }

    private fun addRow(rows: MutableList<Row>, container: LinearLayout, saved: IssuedDocument) {
        val root = LayoutInflater.from(this).inflate(R.layout.row_document, container, false)
        container.addView(root)
        val row = Row(
            saved.dateMillis,
            TimeField(root, R.id.docHour, R.id.docMinute).apply { value = saved.time },
            StationButton(root.findViewById(R.id.docStationButton), "Станция выдачи", saved.station)
        )
        val dateButton = root.findViewById<Button>(R.id.docDateButton)
        fun setDate(millis: Long) {
            row.dateMillis = millis
            dateButton.text = DateChooser.label(millis)
        }
        setDate(saved.dateMillis)
        root.findViewById<Button>(R.id.docDatePrev).setOnClickListener { setDate(MoscowTime.shiftDays(row.dateMillis, -1)) }
        root.findViewById<Button>(R.id.docDateNext).setOnClickListener { setDate(MoscowTime.shiftDays(row.dateMillis, 1)) }
        dateButton.setOnClickListener { DateChooser.show(this, row.dateMillis) { setDate(it) } }
        root.findViewById<Button>(R.id.docRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            rebindKeypad()
        }
        rows.add(row)
    }

    private fun rebindKeypad() = bindKeypad((certificates + warnings).flatMap { it.time.specs() })

    private fun trainText(): String {
        fun value(text: String) = text.ifBlank { "—" }
        return "Локомотив: ${value(draft.locoSeries)} №${value(draft.locoNumber)}\n" +
            "Поезд №${value(draft.trainNumber)}, вес ${value(draft.bruttoT)}, осей ${value(draft.axles)}"
    }
}
