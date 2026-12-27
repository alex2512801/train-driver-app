package ru.traindriver.routes

import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.EnergyCheck
import ru.traindriver.routes.route.EnergyMeter
import ru.traindriver.routes.route.EnergyNorm
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MeterScreen
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore

/**
 * Вкладка "Электроэнергия" — см. doc-комментарий в activity_route_energy.xml и в
 * RouteEntry.kt. По 3 счётчика тяги и рекуперации, остальные добавляются.
 */
class RouteEnergyActivity : KeypadEntryActivity() {

    private class MeterRow(val name: String, val traction: Boolean, val prinyato: EditText, val sdano: EditText, val note: TextView) {
        fun meter() = EnergyMeter(prinyato.text.toString(), sdano.text.toString())
    }

    private val rows = mutableListOf<MeterRow>()
    private lateinit var draft: RouteEntry
    private var tractionOk = true
    private var regenOk = true
    private var hundredths = true
    private val camera = MeterCamera(this, ::showReadings)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_energy)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        tractionOk = draft.tractionMetersOk
        regenOk = draft.regenMetersOk
        hundredths = draft.metersInHundredths

        draft.tractionMeters.forEach { addRow(traction = true, saved = it) }
        draft.regenMeters.forEach { addRow(traction = false, saved = it) }
        findViewById<Button>(R.id.reePhotoButton).setOnClickListener { camera.start() }
        findViewById<Button>(R.id.reeAddTractionButton).setOnClickListener { addMeter(traction = true) }
        findViewById<Button>(R.id.reeAddRegenButton).setOnClickListener { addMeter(traction = false) }
        findViewById<Button>(R.id.reeTractionOkButton).setOnClickListener { tractionOk = !tractionOk; refreshAll() }
        findViewById<Button>(R.id.reeRegenOkButton).setOnClickListener { regenOk = !regenOk; refreshAll() }
        findViewById<Button>(R.id.reeDecimalsButton).setOnClickListener { hundredths = !hundredths; refreshAll() }
        refreshAll()
        bindMeters()

        findViewById<Button>(R.id.reeDoneButton).setOnClickListener { finishWithCheck() }
        autosave { withMeters(it) }
    }

    private fun addMeter(traction: Boolean) {
        val row = addRow(traction, EnergyMeter())
        bindMeters()
        row.prinyato.requestFocus()
    }

    /** Прочитанное с фото показывается рядом с самим снимком: записывается только после проверки глазами. */
    private fun showReadings(readings: MeterScreen.Readings, photo: Bitmap) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_meter_readings, null)
        view.findViewById<ImageView>(R.id.mrPhoto).setImageBitmap(photo)
        fun lines(title: String, values: List<String?>) = title + values.mapIndexed { i, value -> "\n  N${i + 1}: ${value ?: "не прочиталось"}" }.joinToString("")
        view.findViewById<TextView>(R.id.mrText).text = lines("Расход (тяга)", readings.traction) + "\n" + lines("Рекуперация", readings.regen)
        val warnings = listOfNotNull(
            readings.locoNumber?.takeIf { draft.locoNumber.isNotBlank() && it != draft.locoNumber }?.let { "На дисплее электровоз $it, а в маршруте ${draft.locoNumber}." },
            if (readings.isFull) null else "Что не прочиталось, впишите сами или снимите ещё раз."
        )
        view.findViewById<TextView>(R.id.mrWarning).apply {
            text = warnings.joinToString("\n")
            visibility = if (warnings.isEmpty()) View.GONE else View.VISIBLE
        }
        val dialog = AlertDialog.Builder(this).setTitle("Сверьте с фото").setView(view).setNegativeButton("Отмена", null).create()
        for ((id, name, field) in listOf<Triple<Int, String, (MeterRow) -> EditText>>(Triple(R.id.mrPrinyato, "Принято") { it.prinyato }, Triple(R.id.mrSdano, "Сдано") { it.sdano })) {
            view.findViewById<Button>(id).apply {
                val filled = rows.any { field(it).text.isNotEmpty() }
                text = "Записать в «$name»" + if (filled) " (заменить)" else ""
                setOnClickListener {
                    write(readings, field)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun write(readings: MeterScreen.Readings, field: (MeterRow) -> EditText) {
        currentFocus?.clearFocus()
        for ((traction, values) in listOf(true to readings.traction, false to readings.regen)) {
            while (rows.count { it.traction == traction } < values.size) addRow(traction, EnergyMeter())
            rows.filter { it.traction == traction }.zip(values).forEach { (row, value) -> if (value != null) field(row).setText(value) }
        }
        bindMeters()
        rows.forEach { refreshNote(it) }
    }

    /** Порядок стрелок: при приёмке списывают все "принято" (тяга, рекуперация), при сдаче — все "сдано". */
    private fun bindMeters() {
        val ordered = rows.sortedBy { !it.traction }
        bindKeypad((ordered.map { it.prinyato } + ordered.map { it.sdano }).map { InputSpec(it, MAX_DIGITS) })
    }

    /** У счётчиков одного электровоза показания одной длины, сначала сверяемся с парным. */
    override fun expectedLength(field: EditText): Int? {
        val pair = rows.find { it.prinyato === field || it.sdano === field }?.let { if (it.prinyato === field) it.sdano else it.prinyato }
        return pair?.text?.length?.takeIf { it > 0 }
    }

    private fun withMeters(entry: RouteEntry) = entry.copy(
        tractionMeters = RoutesStore.trimMeters(meters(traction = true)), regenMeters = RoutesStore.trimMeters(meters(traction = false)),
        tractionMetersOk = tractionOk, regenMetersOk = regenOk, metersInHundredths = hundredths
    )

    private fun refreshAll() {
        findViewById<Button>(R.id.reeTractionOkButton).text = if (tractionOk) "Счётчики исправны" else "НЕИСПРАВНЫ"
        findViewById<Button>(R.id.reeRegenOkButton).text = if (regenOk) "Счётчики исправны" else "НЕИСПРАВНЫ"
        findViewById<Button>(R.id.reeDecimalsButton).text =
            if (hundredths) "Последние две цифры — сотые" else "Последняя цифра — десятые"
        rows.forEach { refreshNote(it) }
        refreshTotal()
    }

    private fun meters(traction: Boolean) = rows.filter { it.traction == traction }.map { it.meter() }

    private fun addRow(traction: Boolean, saved: EnergyMeter): MeterRow {
        val container = findViewById<LinearLayout>(if (traction) R.id.reeTractionContainer else R.id.reeRegenContainer)
        val name = (if (traction) "Тяга " else "Рекуп. ") + (container.childCount + 1)
        val root = LayoutInflater.from(this).inflate(R.layout.row_energy_meter, container, false)
        container.addView(root)
        root.findViewById<TextView>(R.id.meterLabel).text = name
        val row = MeterRow(name, traction, root.findViewById(R.id.meterPrinyato), root.findViewById(R.id.meterSdano), root.findViewById(R.id.meterNote))
        for ((field, value) in listOf(row.prinyato to saved.prinyato, row.sdano to saved.sdano)) {
            field.setText(value)
            field.doAfterTextChanged {
                refreshNote(row)
                refreshTotal()
            }
            field.setOnFocusChangeListener { _, _ -> refreshNote(row) }
        }
        rows.add(row)
        return row
    }

    private fun refreshNote(row: MeterRow) {
        val meter = row.meter()
        // Пока показание набирают, оно короче принятого и потому "меньше" — это ещё не ошибка.
        val typing = (row.sdano.isFocused || row.prinyato.isFocused) && meter.sdano.length < meter.prinyato.length
        val text = if (typing) "" else EnergyCheck.note(meter, row.traction, withMeters(draft).meterDivisor)
        row.note.text = text
        row.note.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        row.note.setTextColor(
            when {
                meter.isWrong -> getColor(R.color.bad)
                row.traction && meter.difference == 0L -> getColor(R.color.warning)
                else -> getColor(R.color.text_dim)
            }
        )
    }

    private fun refreshTotal() {
        val entry = withMeters(draft)
        val total = EnergyCheck.total(entry.tractionMeters, if (regenOk) entry.regenMeters else emptyList(), entry.meterDivisor)
        val result = EnergyNorm.calculate(entry, EnergyNormTable.load(this))
        val norm = result.norm?.let { "Норма: ${EnergyNorm.number(it)}" } ?: "Нормы нет: ${result.problem}"
        findViewById<TextView>(R.id.reeTotalText).text =
            listOfNotNull("Итого: ${total ?: "—"}", norm, EnergyNorm.savingText(result)).joinToString("\n")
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
