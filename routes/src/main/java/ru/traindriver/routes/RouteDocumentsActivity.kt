package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.IssuedDocument
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/** Раздел 9 "Документы в расшифровку": документы добавляют по одному, сначала выбирая вид. У ВУ-45 и
 *  ДУ-61 вписывают только дату, время и станцию выдачи, остальное берётся из раздела 1. */
class RouteDocumentsActivity : KeypadEntryActivity() {

    private enum class Kind(val title: String, val hasTrain: Boolean) {
        CERTIFICATE("ВУ-45", true), WARNING("ДУ-61", true), REPORT("Рапорт", false), OTHER("Произвольный", false)
    }

    private class Row(val kind: Kind, var dateMillis: Long, val time: TimeField, val station: StationButton, val text: EditText) {
        fun document() = IssuedDocument(dateMillis, time.value, station.value, text.text.toString().trim())
    }

    private val rows = mutableListOf<Row>()
    private lateinit var container: LinearLayout
    private lateinit var draft: RouteEntry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_documents)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        container = findViewById(R.id.rdDocuments)
        draft.brakeCertificates.forEach { addRow(Kind.CERTIFICATE, it) }
        draft.warningForms.forEach { addRow(Kind.WARNING, it) }
        draft.reports.forEach { addRow(Kind.REPORT, it) }
        draft.otherDocuments.forEach { addRow(Kind.OTHER, it) }
        rowsChanged()

        val note = findViewById<EditText>(R.id.rdNoteInput).apply { setText(draft.dokDecoding) }
        if (draft.dokDecoding.isBlank()) for (id in listOf(R.id.rdNoteLabel, R.id.rdNoteInput)) findViewById<View>(id).visibility = View.GONE

        findViewById<Button>(R.id.rdAddButton).setOnClickListener { chooseKind() }
        findViewById<Button>(R.id.rdDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(
                brakeCertificates = filled(Kind.CERTIFICATE), warningForms = filled(Kind.WARNING),
                reports = filled(Kind.REPORT), otherDocuments = filled(Kind.OTHER), dokDecoding = note.text.toString()
            )
        }
    }

    private fun chooseKind() {
        val kinds = Kind.values()
        AlertDialog.Builder(this).setTitle("Какой документ добавить")
            .setItems(kinds.map { it.title }.toTypedArray()) { _, which ->
                val root = addRow(kinds[which], blank())
                rowsChanged()
                // Новый документ внизу списка: показываем его целиком.
                root.post { root.requestRectangleOnScreen(android.graphics.Rect(0, 0, root.width, root.height)) }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Новый документ открывается с датой поездки; пока в нём ничего не поменяли, он не записывается. */
    private fun blank() = IssuedDocument(draft.dateMillis)

    private fun filled(kind: Kind) = rows.filter { it.kind == kind }.map { it.document() }.filter { it != blank() }

    private fun addRow(kind: Kind, saved: IssuedDocument): View {
        val root = LayoutInflater.from(this).inflate(R.layout.row_document, container, false)
        container.addView(root)
        root.findViewById<TextView>(R.id.docTitle).text = kind.title
        val row = Row(
            kind,
            saved.dateMillis,
            TimeField(root, R.id.docHour, R.id.docMinute).apply { value = saved.time },
            StationButton(root.findViewById(R.id.docStationButton), "Станция выдачи", saved.station),
            root.findViewById<EditText>(R.id.docText).apply {
                setText(saved.text)
                visibility = if (kind.hasTrain) View.GONE else View.VISIBLE
            }
        )
        root.findViewById<TextView>(R.id.docTrainText).apply {
            text = trainText()
            visibility = if (kind.hasTrain) View.VISIBLE else View.GONE
        }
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
            rowsChanged()
        }
        rows.add(row)
        return root
    }

    private fun rowsChanged() {
        findViewById<View>(R.id.rdEmptyText).visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        bindKeypad(rows.flatMap { it.time.specs() })
    }

    private fun trainText(): String {
        fun value(text: String) = text.ifBlank { "—" }
        return "Локомотив: ${value(draft.locoSeries)} №${value(draft.locoNumber)}\n" +
            "Поезд №${value(draft.trainNumber)}, вес ${value(draft.bruttoT)}, осей ${value(draft.axles)}"
    }
}
