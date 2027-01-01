package ru.traindriver.routes

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import ru.traindriver.routes.route.DocumentName
import ru.traindriver.routes.route.IssuedDocument
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.VoiceKind
import ru.traindriver.routes.route.VoicePhrase
import ru.traindriver.routes.route.VoiceTrip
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

        fun specs() = time.specs() + InputSpec(train, 5, isVisible = { kind.hasTrain }) +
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
            root.findViewById<Button>(R.id.docDictateFieldsButton).text = if (kind.hasStation) "Сказать дату, время, станцию" else "Сказать дату и время"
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
    /** Когда открыли CamScanner; 0 — скана оттуда не ждём. */
    private var scannerOpened = 0L
    /** После запуска CamScanner этот экран действительно уходил с глаз. */
    private var wentAway = false
    private var scanDialog: AlertDialog? = null

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { photoTaken() }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        takeTarget()?.let { if (uris.isNotEmpty()) addFiles(it, uris) }
    }
    private val photoAccess = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { startScanner() }
    private val scanner = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages.orEmpty().map { it.imageUri }
        takeTarget()?.let { if (pages.isNotEmpty()) addFiles(it, pages) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_documents)
        isOpen = true

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        container = findViewById(R.id.rdDocuments)
        draft.brakeCertificates.forEach { addRow(Kind.CERTIFICATE, it) }
        draft.warningForms.forEach { addRow(Kind.WARNING, it) }
        draft.reports.forEach { addRow(Kind.REPORT, it) }
        draft.otherDocuments.forEach { addRow(Kind.OTHER, it) }
        rowsChanged()
        photo = savedInstanceState?.getString(KEY_PHOTO)
        scannerOpened = savedInstanceState?.getLong(KEY_SCANNER) ?: 0
        wentAway = true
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
        outState.putLong(KEY_SCANNER, scannerOpened)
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
        onClick(R.id.docDictateButton) { dictateComment(row) }
        onClick(R.id.docDictateFieldsButton) { dictateFields(row) }
        onClick(R.id.docScanHereButton) { scanHere(row) }
        onClick(R.id.docScanButton) { openScanner(row) }
        onClick(R.id.docPhotoButton) { takePhoto(row) }
        onClick(R.id.docFileButton) {
            target = row
            scannerOpened = 0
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

    private fun dictateComment(row: Row) = row.text.let {
        it.setSelection(it.text.length)
        voice.fill(it, VoiceKind.TEXT)
    }

    private fun dictateFields(row: Row) {
        fun parse(said: String) = VoicePhrase.parse(said, draft.dateMillis, System.currentTimeMillis())
        voice.listen(
            if (row.kind.hasStation) "Дата, время, станция" else "Дата и время",
            if (row.kind.hasStation) "Например: восемнадцатое декабря, шестнадцать тридцать семь, Карымская" else "Например: восемнадцатое декабря, шестнадцать тридцать семь",
            words = VoicePhrase.DATE_WORDS + if (row.kind.hasStation) VoiceTrip.PLACE_WORDS else emptyList(),
            isComplete = { said -> parse(said).let { it.dateMillis != null && it.time != null && (it.station != null || !row.kind.hasStation) } }
        ) { said ->
            val phrase = parse(said)
            phrase.dateMillis?.let { row.dateMillis = it }
            phrase.time?.let { row.time.value = it }
            val station = phrase.station?.takeIf { row.kind.hasStation }
            when {
                station == null -> if (phrase.dateMillis == null && phrase.time == null) message("Не понял: «$said». Скажите, например: «восемнадцатое декабря, шестнадцать тридцать семь, Карымская».")
                station.sure -> row.station.set(station.nearest.first())
                else -> askStation(row, station)
            }
        }
    }

    private fun askStation(row: Row, station: VoicePhrase.Station) {
        val names = station.nearest + station.heard
        AlertDialog.Builder(this).setTitle("Какая станция?")
            .setItems((station.nearest + "Вписать: ${station.heard}" + "Другая…").toTypedArray()) { _, which ->
                if (which < names.size) row.station.set(names[which]) else row.station.choose()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Сканер прямо в программе: сам находит края листа и сразу возвращает готовые страницы. */
    private fun scanHere(row: Row) {
        target = row
        scannerOpened = 0
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(DocumentFiles.MAX_COUNT - shownFiles(row).size)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { scanner.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener {
                target = null
                if (!isDestroyed) message("Сканер не открылся: ${it.message ?: it}.\n\nПервый раз ему нужен интернет. Пока можно снять через CamScanner или «Снять».")
            }
    }

    /** CamScanner открывается сам, а скан забираем из галереи, см. [ScannerGallery]. Если он туда не
     *  сохраняет, остаётся "Поделиться" → "Маршруты". */
    private fun openScanner(row: Row) {
        if (packageManager.getLaunchIntentForPackage(ScannerGallery.PACKAGE) == null) {
            message("CamScanner на телефоне не найден. Скан из любой другой программы можно передать сюда через «Поделиться» → «${getString(R.string.app_name)}».")
            return
        }
        target = row
        val allowed = ScannerGallery.isAllowed(this)
        val intro = getPreferences(MODE_PRIVATE)
        if (allowed && intro.getBoolean(KEY_SCANNER_INTRO, false)) return startScanner()
        AlertDialog.Builder(this).setTitle("Как вернуть скан сюда")
            .setMessage(
                "CamScanner сам скан не отдаёт, его надо передать. Любым способом:\n\n" +
                    "1. В CamScanner у готового скана нажмите «Поделиться», выберите JPG или PDF, а в списке программ — «${getString(R.string.app_name)}».\n\n" +
                    "2. Или сохраните скан в галерею и вернитесь сюда — он приложится сам." +
                    if (allowed) "" else " Для этого разрешите доступ ко всем фото, не к выбранным."
            )
            .setPositiveButton("Открыть CamScanner") { _, _ ->
                intro.edit().putBoolean(KEY_SCANNER_INTRO, true).apply()
                if (allowed) startScanner() else photoAccess.launch(ScannerGallery.PERMISSIONS)
            }
            .setNegativeButton("Отмена") { _, _ -> target = null }
            .setOnCancelListener { target = null }
            .show()
    }

    private fun startScanner() {
        val intent = packageManager.getLaunchIntentForPackage(ScannerGallery.PACKAGE) ?: return
        scannerOpened = System.currentTimeMillis()
        wentAway = false
        startActivity(intent)
        Toast.makeText(this, "Готовый скан: «Поделиться» → «${getString(R.string.app_name)}»" + if (ScannerGallery.isAllowed(this)) " или сохраните в галерею" else "", Toast.LENGTH_LONG).show()
    }

    override fun onStop() {
        super.onStop()
        wentAway = true
    }

    /** Вернулись из CamScanner: забрать снятое. Галерея узнаёт о снимке не сразу, поэтому две попытки.
     *  Сразу после его запуска экран может ещё раз получить onResume — тогда искать рано. */
    private fun takeScans(lastTry: Boolean = false) {
        val row = target ?: return
        val opened = scannerOpened
        if (opened == 0L || !wentAway) return
        if (!ScannerGallery.isAllowed(this)) return scanNotFound(row)
        thread {
            val found = runCatching { ScannerGallery.since(applicationContext, opened) }.getOrNull()
            runOnUiThread {
                if (isDestroyed || scannerOpened != opened || target !== row) return@runOnUiThread
                when {
                    found != null && found.uris.isNotEmpty() -> {
                        scannerOpened = 0
                        target = null
                        if (found.sure) addFiles(row, found.uris) else askNewPhotos(row, found.uris)
                    }
                    lastTry -> scanNotFound(row)
                    else -> row.root.postDelayed({ takeScans(lastTry = true) }, GALLERY_DELAY_MS)
                }
            }
        }
    }

    private fun askNewPhotos(row: Row, uris: List<Uri>) {
        AlertDialog.Builder(this).setMessage("Пока вы были в CamScanner, в галерее появилось новых снимков: ${uris.size}. Приложить к документу «${title(row)}»?")
            .setPositiveButton("Приложить") { _, _ -> addFiles(row, uris) }
            .setNegativeButton("Нет", null)
            .show()
    }

    /** Скан остался в CamScanner. Документ по-прежнему его ждёт: "Поделиться" придёт прямо сюда. */
    private fun scanNotFound(row: Row) {
        if (scanDialog?.isShowing == true) return
        scanDialog = AlertDialog.Builder(this).setTitle("Скан сюда не попал")
            .setMessage("Он остался в CamScanner. Откройте его там, нажмите «Поделиться», выберите JPG или PDF и в списке программ — «${getString(R.string.app_name)}».\n\nПроще — «Сканировать здесь»: лист обрежется так же, а передавать ничего не нужно.")
            .setPositiveButton("Сканировать здесь") { _, _ -> scanHere(row) }
            .setNeutralButton("В CamScanner") { _, _ -> startScanner() }
            .setNegativeButton("Закрыть") { _, _ ->
                target = null
                scannerOpened = 0
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        val names = SharedFiles.take()
        // Без снимков из "Поделиться" строку не трогать: её ещё ждут камера или выбор файла.
        if (names.isEmpty()) return takeScans()
        scannerOpened = 0
        scanDialog?.dismiss()
        val row = takeTarget() ?: return askDocument(names)
        attach(row, names)
        Toast.makeText(this, "Приложено: ${title(row)}", Toast.LENGTH_SHORT).show()
    }

    private fun askDocument(names: List<String>) {
        val kinds = Kind.values()
        val existing = rows.toList()
        AlertDialog.Builder(this).setTitle("К какому документу приложить").setCancelable(false)
            .setItems((existing.map { title(it) } + kinds.map { "Новый: ${it.title}" }).toTypedArray()) { _, which ->
                val row = existing.getOrNull(which) ?: addRow(kinds[which - existing.size], blank()).also { rowsChanged() }
                attach(row, names)
                row.root.post { row.root.requestRectangleOnScreen(Rect(0, 0, row.root.width, row.root.height)) }
            }
            .setNegativeButton("Не прикладывать", null)
            .show()
    }

    private fun attach(row: Row, names: List<String>) {
        val free = DocumentFiles.MAX_COUNT - shownFiles(row).size
        row.files.addAll(names.take(free))
        showFiles(row)
        if (names.size > free) message(TOO_MANY)
    }

    /** "ВУ-45 18.12.2026 16-37 Карымская" — так документ называется на экране. */
    private fun title(row: Row): String =
        listOf(row.kind.title, MoscowTime.format("dd.MM.yyyy").format(row.dateMillis), row.time.value.replace(':', '-'), row.station.value).filter { it.isNotBlank() }.joinToString(" ")

    /** Имя файла при отправке, см. [DocumentName]: снимки одного вида документов нумеруются подряд за всю поездку. */
    private fun title(row: Row, name: String): String {
        val files = rows.filter { it.kind == row.kind }.flatMap { shownFiles(it) }
        return DocumentName.of(row.kind.title, draft, files.indexOf(name) + 1, files.size) + DocumentFiles.extension(name)
    }

    override fun onDestroy() {
        super.onDestroy()
        isOpen = false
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
        if (uris.size > free) problems.add(TOO_MANY)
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
        for (id in listOf(R.id.docScanHereButton, R.id.docScanButton, R.id.docPhotoButton, R.id.docFileButton)) row.root.findViewById<Button>(id).apply {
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
                    setTextColor(getColor(R.color.text_main))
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
        val files = shownFiles(row)
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add("Открыть" to { open(Intent(Intent.ACTION_VIEW).setDataAndType(DocumentFiles.uri(this, name), DocumentFiles.type(name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) })
        actions.add("Отправить" to { send(row, listOf(name)) })
        if (files.size > 1) actions.add("Отправить все (${files.size})" to { send(row, files) })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) actions.add("Сохранить в «Загрузки»" to {
            var saved = 0
            withProgress({ files.forEach { DocumentFiles.saveToDownloads(this, it, title(row, it)); saved++ } }) { error ->
                message(if (error == null) "Сохранено в папку «Загрузки», файлов: $saved. Название: «${title(row, files.first())}»." else "Не сохранилось: ${error.message ?: error}.")
            }
        })
        actions.add("Удалить" to {
            confirm("Удалить вложение?") {
                row.files.remove(name)
                showFiles(row)
            }
        })
        AlertDialog.Builder(this).setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }.show()
    }

    private fun send(row: Row, names: List<String>) {
        val uris = ArrayList(names.map { DocumentFiles.uri(this, it, title(row, it)) })
        val type = names.map { DocumentFiles.type(it) }.distinct().singleOrNull() ?: "*/*"
        val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size == 1) intent.putExtra(Intent.EXTRA_STREAM, uris[0]) else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        // Без ClipData право читать файлы не передаётся через окно выбора программы.
        intent.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        open(Intent.createChooser(intent, "Отправить"))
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

    companion object {
        /** Экран есть в памяти: снимки из "Поделиться" можно отдать прямо ему. */
        var isOpen = false
            private set
        private const val TOO_MANY = "Лишние файлы не добавлены: в документ можно вложить не больше ${DocumentFiles.MAX_COUNT}."
        private const val KEY_PHOTO = "photo"
        private const val KEY_SCANNER = "scanner"
        private const val KEY_SCANNER_INTRO = "scanner_intro"
        private const val GALLERY_DELAY_MS = 1_500L
        private const val KEY_TARGET = "target"
        private const val THUMBNAIL_DP = 60
    }
}
