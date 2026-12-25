package ru.traindriver.routes

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.IssuedDocument
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import java.util.Calendar
import kotlin.concurrent.thread

/** Раздел 9 "Документы в расшифровку": документы добавляют по одному, сначала выбирая вид. У каждого
 *  вида свои поля, как в рабочей программе; данные поезда берутся из раздела 1. */
class RouteDocumentsActivity : KeypadEntryActivity() {

    private enum class Kind(val title: String, val hasStation: Boolean, val hasTrain: Boolean, val hasLoad: Boolean) {
        CERTIFICATE("ВУ-45", true, true, true), WARNING("ДУ-61", true, true, false),
        REPORT("Рапорт", true, false, false), OTHER("Произвольный", false, false, false)
    }

    private inner class Row(val root: View, var kind: Kind, saved: IssuedDocument) {
        var dateMillis = saved.dateMillis
            set(value) {
                field = value
                root.findViewById<Button>(R.id.docDateButton).text = DateChooser.label(value)
            }
        val time = TimeField(root, R.id.docHour, R.id.docMinute).apply { value = saved.time }
        val station = StationButton(root.findViewById(R.id.docStationButton), "Станция выдачи", saved.station)
        val text: EditText = root.findViewById<EditText>(R.id.docText).apply { setText(saved.text) }
        val train = numberField(R.id.docTrain, saved.trainNumber, draft.trainNumber)
        val weight = numberField(R.id.docWeight, saved.weight, draft.bruttoT)
        val axles = numberField(R.id.docAxles, saved.axles, draft.axles)
        val files = saved.files.toMutableList()

        private fun numberField(id: Int, own: String, common: String) = root.findViewById<EditText>(id).apply { setText(own.ifBlank { common }) }

        fun specs() = time.specs() + InputSpec(train, 4, isVisible = { kind.hasTrain }) +
            InputSpec(weight, 5, isVisible = { kind.hasLoad }) + InputSpec(axles, 3, isVisible = { kind.hasLoad })

        fun document(): IssuedDocument {
            // Совпавшее с разделом 1 не записывается: исправят там — поменяется и здесь.
            fun own(field: EditText, shown: Boolean, common: String) = field.text.toString().takeIf { shown && it != common } ?: ""
            return IssuedDocument(
                dateMillis, time.value, station.value, text.text.toString().trim(),
                own(train, kind.hasTrain, draft.trainNumber), own(weight, kind.hasLoad, draft.bruttoT), own(axles, kind.hasLoad, draft.axles), files.toList()
            )
        }

        fun showKind() {
            fun show(id: Int, visible: Boolean) { root.findViewById<View>(id).visibility = if (visible) View.VISIBLE else View.GONE }
            root.findViewById<Button>(R.id.docKindButton).text = "${kind.title}  ▾"
            show(R.id.docStationRow, kind.hasStation || station.value.isNotBlank())
            show(R.id.docLocoText, kind.hasLoad)
            show(R.id.docTrainRow, kind.hasTrain)
            show(R.id.docLoadRow, kind.hasLoad)
        }
    }

    private val rows = mutableListOf<Row>()
    private lateinit var container: LinearLayout
    private lateinit var draft: RouteEntry

    /** Документ, для которого открыли выбор файла или диктовку. Пока ждём ответа, записывается даже
     *  пустым: если телефон выгрузит программу, ответ придёт уже в заново открытый экран. */
    private var target: Row? = null
    /** Снимок, который сейчас делает камера: имя уже стоит в документе. */
    private var photo: String? = null

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { photoTaken() }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        takeTarget()?.let { if (uris.isNotEmpty()) addFiles(it, uris) }
    }
    private val dictation = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        takeTarget()?.let { row ->
            if (!said.isNullOrBlank()) row.text.setText(listOf(row.text.text.toString().trim(), said).filter { it.isNotEmpty() }.joinToString(" "))
        }
    }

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
        photo = savedInstanceState?.getString(KEY_PHOTO)
        savedInstanceState?.getIntArray(KEY_TARGET)?.let { (kind, index) -> target = rows.filter { it.kind.ordinal == kind }.getOrNull(index) }

        val note = findViewById<EditText>(R.id.rdNoteInput).apply { setText(draft.dokDecoding) }
        if (draft.dokDecoding.isBlank()) for (id in listOf(R.id.rdNoteLabel, R.id.rdNoteInput)) findViewById<View>(id).visibility = View.GONE

        findViewById<Button>(R.id.rdAddButton).setOnClickListener { addDocument() }
        findViewById<Button>(R.id.rdDoneButton).setOnClickListener { finish() }
        autosave { current ->
            fun documents(kind: Kind) = filled(kind).map { it.document() }
            current.copy(
                brakeCertificates = documents(Kind.CERTIFICATE), warningForms = documents(Kind.WARNING),
                reports = documents(Kind.REPORT), otherDocuments = documents(Kind.OTHER), dokDecoding = note.text.toString()
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PHOTO, photo)
        target?.let { outState.putIntArray(KEY_TARGET, intArrayOf(it.kind.ordinal, filled(it.kind).indexOf(it))) }
    }

    private fun chooseKind(title: String, onChosen: (Kind) -> Unit) {
        val kinds = Kind.values()
        AlertDialog.Builder(this).setTitle(title)
            .setItems(kinds.map { it.title }.toTypedArray()) { _, which -> onChosen(kinds[which]) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun addDocument() = chooseKind("Какой документ добавить") { kind ->
        val root = addRow(kind, blank()).root
        rowsChanged()
        // Новый документ внизу списка: показываем его целиком.
        root.post { root.requestRectangleOnScreen(Rect(0, 0, root.width, root.height)) }
    }

    /** Новый документ открывается с датой поездки; пока в нём ничего не поменяли, он не записывается. */
    private fun blank() = IssuedDocument(draft.dateMillis)

    private fun filled(kind: Kind) = rows.filter { it.kind == kind && (it === target || it.document() != blank()) }

    private fun addRow(kind: Kind, saved: IssuedDocument): Row {
        val root = LayoutInflater.from(this).inflate(R.layout.row_document, container, false)
        container.addView(root)
        val row = Row(root, kind, saved)
        row.dateMillis = saved.dateMillis
        row.showKind()
        root.findViewById<TextView>(R.id.docLocoText).text = "Локомотив: ${draft.locoSeries.ifBlank { "—" }} №${draft.locoNumber.ifBlank { "—" }}"
        fun onClick(id: Int, action: () -> Unit) = root.findViewById<View>(id).setOnClickListener { action() }
        onClick(R.id.docKindButton) {
            chooseKind("Тип документа") {
                row.kind = it
                row.showKind()
                refreshKeypadTargets()
            }
        }
        onClick(R.id.docDatePrev) { row.dateMillis = MoscowTime.shiftDays(row.dateMillis, -1) }
        onClick(R.id.docDateNext) { row.dateMillis = MoscowTime.shiftDays(row.dateMillis, 1) }
        onClick(R.id.docDateButton) { DateChooser.show(this, row.dateMillis) { row.dateMillis = it } }
        onClick(R.id.docNowButton) {
            val now = System.currentTimeMillis()
            val today = MoscowTime.calendar(now)
            row.dateMillis = MoscowTime.withDate(draft.dateMillis, today[Calendar.YEAR], today[Calendar.MONTH], today[Calendar.DAY_OF_MONTH])
            row.time.value = MoscowTime.format("HH:mm").format(now)
        }
        onClick(R.id.docDictateButton) { dictate(row) }
        onClick(R.id.docPhotoButton) { takePhoto(row) }
        onClick(R.id.docFileButton) {
            target = row
            launch(picker, arrayOf("image/*", "application/pdf"), "На телефоне нет программы для выбора файлов.")
        }
        onClick(R.id.docRemoveButton) {
            if (shownFiles(row).isEmpty()) remove(row) else confirm("Удалить документ вместе со снимками?") { remove(row) }
        }
        rows.add(row)
        showFiles(row)
        return row
    }

    private fun remove(row: Row) {
        container.removeView(row.root)
        rows.remove(row)
        rowsChanged()
    }

    private fun rowsChanged() {
        findViewById<View>(R.id.rdEmptyText).visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        bindKeypad(rows.flatMap { it.specs() })
    }

    private fun takeTarget(): Row? = target.also { target = null }

    private fun <T> launch(launcher: ActivityResultLauncher<T>, input: T, missing: String) {
        try {
            launcher.launch(input)
        } catch (e: ActivityNotFoundException) {
            target = null
            photo?.let { name -> rows.forEach { it.files.remove(name) } }
            photo = null
            message(missing)
        }
    }

    private fun dictate(row: Row) {
        target = row
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Говорите комментарий")
        launch(dictation, intent, "На телефоне нет распознавания речи. Нажмите на поле комментария и диктуйте через микрофон на клавиатуре.")
    }

    private fun takePhoto(row: Row) {
        val name = DocumentFiles.newPhoto(this)
        photo = name
        row.files.add(name)
        launch(camera, DocumentFiles.uri(this, name), "На телефоне нет программы «Камера».")
    }

    /** Одни камеры при отмене оставляют пустой файл, другие не создают; готовый снимок виден по размеру. */
    private fun photoTaken() {
        val name = photo ?: return
        photo = null
        val row = rows.firstOrNull { name in it.files } ?: return
        val file = DocumentFiles.file(this, name)
        if (file.length() == 0L) {
            file.delete()
            row.files.remove(name)
            return
        }
        withProgress({ DocumentFiles.shrink(file) }) { error ->
            if (error != null) row.files.remove(name)
            showFiles(row)
            if (error != null) message("Снимок не добавлен: ${error.message ?: error}.")
        }
    }

    private fun addFiles(row: Row, uris: List<Uri>) {
        val free = DocumentFiles.MAX_COUNT - shownFiles(row).size
        val added = mutableListOf<String>()
        val problems = mutableListOf<String>()
        if (uris.size > free) problems.add("Лишние файлы не добавлены: в документ можно вложить не больше ${DocumentFiles.MAX_COUNT}.")
        withProgress({
            for (uri in uris.take(free)) {
                runCatching { DocumentFiles.add(this, uri) }.onSuccess { added.add(it) }.onFailure { problems.add("Файл не добавлен: ${it.message ?: it}.") }
            }
        }) {
            row.files.addAll(added)
            showFiles(row)
            if (problems.isNotEmpty()) message(problems.distinct().joinToString("\n"))
        }
    }

    private fun withProgress(work: () -> Unit, done: (Throwable?) -> Unit) {
        val progress = AlertDialog.Builder(this).setMessage("Добавляю…").setCancelable(false).show()
        thread {
            val error = runCatching(work).exceptionOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                progress.dismiss()
                done(error)
            }
        }
    }

    private fun shownFiles(row: Row) = row.files.filter { DocumentFiles.file(this, it).length() > 0 }

    private fun showFiles(row: Row) {
        val files = shownFiles(row)
        val full = files.size >= DocumentFiles.MAX_COUNT
        row.root.findViewById<TextView>(R.id.docFilesText).text = "Вложения: ${files.size} из ${DocumentFiles.MAX_COUNT}"
        for (id in listOf(R.id.docPhotoButton, R.id.docFileButton)) row.root.findViewById<Button>(id).apply {
            isEnabled = !full
            alpha = if (full) 0.4f else 1f
        }
        val line = row.root.findViewById<LinearLayout>(R.id.docFiles)
        line.removeAllViews()
        line.weightSum = DocumentFiles.MAX_COUNT.toFloat()
        val side = (THUMBNAIL_DP * resources.displayMetrics.density).toInt()
        for (name in files) {
            val view = if (DocumentFiles.isPdf(name)) {
                TextView(this).apply {
                    text = "PDF"
                    gravity = Gravity.CENTER
                    setTextColor(0xFFFFFFFF.toInt())
                }
            } else {
                ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    thread {
                        val image = DocumentFiles.thumbnail(applicationContext, name, side)
                        runOnUiThread { setImageBitmap(image) }
                    }
                }
            }
            view.setBackgroundResource(R.drawable.bg_header_toggle)
            view.contentDescription = "Вложение"
            view.setOnClickListener { fileMenu(row, name) }
            line.addView(view, LinearLayout.LayoutParams(0, side, 1f).apply { marginEnd = side / 16 })
        }
    }

    private fun fileMenu(row: Row, name: String) {
        AlertDialog.Builder(this).setItems(arrayOf("Открыть", "Отправить", "Удалить")) { _, which ->
            val uri = DocumentFiles.uri(this, name)
            val type = DocumentFiles.type(name)
            when (which) {
                0 -> open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                1 -> open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Отправить"))
                else -> confirm("Удалить вложение?") {
                    row.files.remove(name)
                    showFiles(row)
                }
            }
        }.show()
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            message("На телефоне нет программы, которая откроет этот файл.")
        }
    }

    private fun confirm(question: String, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage(question).setPositiveButton("Удалить") { _, _ -> action() }.setNegativeButton("Отмена", null).show()
    }

    private fun message(text: String) {
        AlertDialog.Builder(this).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    private companion object {
        const val KEY_PHOTO = "photo"
        const val KEY_TARGET = "target"
        const val THUMBNAIL_DP = 60
    }
}
