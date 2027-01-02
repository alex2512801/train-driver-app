package ru.traindriver.routes

import android.content.Intent
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.TabStopSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.LocomotiveTable
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RestReport
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore
import ru.traindriver.routes.route.TripCheck
import ru.traindriver.routes.route.VoiceTrip
import ru.traindriver.routes.route.MonthSummary

/**
 * "Новый маршрут" / редактирование записи — ХАБ приложения "Маршруты" (не одна длинная форма,
 * машинист явно попросил "чтобы это все было вот по этим, как по кнопкам отдельно было").
 * Дата + разделы (Время и направление/Электровоз и поезд/Электроэнергия/Следование пассажиром/Информация о следовании и др.),
 * каждая — свой Activity; все вместе редактируют один черновик в RouteDraftStore (см.
 * doc-комментарий там же в RouteEntry.kt), "Сохранить" записывает его в RoutesStore.
 *
 * Открывается без EXTRA_ROUTE_ID для новой записи (прямо со стартового экрана приложения,
 * кнопка "Новый маршрут"), с ним — для редактирования уже существующей (из списка в
 * RoutesActivity).
 */
class RouteEntryActivity : AppCompatActivity(), VoiceHost {

    companion object {
        const val EXTRA_ROUTE_ID = "route_id"
        const val EXTRA_RESUME_DRAFT = "resume_draft"
        /** Сразу открыть "Документы в расшифровку": туда передали снимки. */
        const val EXTRA_OPEN_DOCUMENTS = "open_documents"

        /** Отступ экрана 16 и половина промежутка между кнопками 5, с запасом. */
        private const val SIDE_SPACE_DP = 22
        private const val MIN_TEXT_DP = 11
        private const val MAX_TWO_LINES_DP = 56
        private const val NUMBER_SAMPLE = "14.  "
        private val CHECKED = mapOf(
            TripCheck.Section.TIME to R.id.reTabPriemkaButton, TripCheck.Section.TRAIN to R.id.reTabTrainButton, TripCheck.Section.ENERGY to R.id.reTabEnergyButton,
            TripCheck.Section.JOURNEY to R.id.reTabJourneyButton, TripCheck.Section.PASSENGER to R.id.reTabPassengerButton, TripCheck.Section.ORDERS to R.id.reTabOrdersButton,
            TripCheck.Section.TRACTION to R.id.reTabTractionButton, TripCheck.Section.MANEUVERS to R.id.reTabManeuversButton, TripCheck.Section.BRAKES to R.id.reTabBrakesButton,
            TripCheck.Section.DOCUMENTS to R.id.reTabDocumentsButton, TripCheck.Section.BRAKE_TESTS to R.id.reTabSpravkaButton, TripCheck.Section.RESTRICTIONS to R.id.reTabRestrictionsButton,
            TripCheck.Section.PRINT to R.id.reTabPrintButton
        )
        private val SECTIONS = listOf(
            R.id.reTabPriemkaButton to RoutePriemkaActivity::class.java,
            R.id.reTabTrainButton to RouteTrainActivity::class.java,
            R.id.reTabEnergyButton to RouteEnergyActivity::class.java,
            R.id.reTabJourneyButton to RouteJourneyActivity::class.java,
            R.id.reTabPassengerButton to RoutePassengerActivity::class.java,
            R.id.reTabOrdersButton to RouteOrdersActivity::class.java,
            R.id.reTabTractionButton to RouteTractionActivity::class.java,
            R.id.reTabManeuversButton to RouteManeuversActivity::class.java,
            R.id.reTabBrakesButton to RouteBrakesActivity::class.java,
            R.id.reTabDocumentsButton to RouteDocumentsActivity::class.java,
            R.id.reTabSpravkaButton to RouteSpravkaActivity::class.java,
            R.id.reTabRestrictionsButton to RouteRestrictionsActivity::class.java,
            R.id.reTabCalcButton to RouteCalcActivity::class.java,
            R.id.reTabPrintButton to RoutePrintActivity::class.java,
            R.id.reTabEmmButton to RouteEmmActivity::class.java,
            R.id.reTabHoursButton to RouteHoursActivity::class.java, R.id.reTabRestButton to RouteRestActivity::class.java
        )
    }

    override val voice = VoiceInput(this)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { RestAlarm.update(this) }
    private val dateFormat = MoscowTime.format("dd.MM.yyyy")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        setContentView(R.layout.activity_route_entry)
        hideSystemUi()

        openDraft(savedInstanceState != null || intent.getBooleanExtra(EXTRA_RESUME_DRAFT, false))
        val draft = RouteDraftStore.draft ?: run { finish(); return }

        if (RoutesStore.find(this, draft.id) != null) {
            findViewById<Button>(R.id.reDeleteButton).visibility = View.VISIBLE
        }

        for ((id, screen) in SECTIONS) findViewById<Button>(id).setOnClickListener { startActivity(Intent(this, screen)) }
        alignTitles(SECTIONS.map { findViewById(it.first) })

        findViewById<Button>(R.id.reVoiceButton).setOnClickListener { sayTrip() }
        findViewById<Button>(R.id.reSaveButton).setOnClickListener { saveWithCheck() }
        findViewById<Button>(R.id.reDeleteButton).setOnClickListener { confirmDelete() }
        findViewById<Button>(R.id.reCloseButton).setOnClickListener { closeWithCheck() }
        onBackPressedDispatcher.addCallback(this) { closeWithCheck() }
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_OPEN_DOCUMENTS, false)) startActivity(Intent(this, RouteDocumentsActivity::class.java))
    }

    /** "5. Информация о следовании": номер стоит отдельно, а перенесённые слова начинаются под
     *  первым словом названия, а не под номером. Шрифт у всех кнопок один — такой, чтобы самое
     *  длинное слово помещалось целиком и при крупном шрифте в телефоне. */
    private fun alignTitles(buttons: List<Button>) {
        val density = resources.displayMetrics.density
        val width = resources.displayMetrics.widthPixels / 2 - SIDE_SPACE_DP * density - buttons[0].paddingStart - buttons[0].paddingEnd
        val paint = TextPaint(buttons[0].paint)
        val words = buttons.flatMap { it.text.split(" ").drop(1) }
        fun indent() = kotlin.math.ceil(paint.measureText(NUMBER_SAMPLE)).toInt()
        while (paint.textSize > density * MIN_TEXT_DP &&
            (indent() + words.maxOf { paint.measureText(it) } > width || paint.fontSpacing * 2 > density * MAX_TWO_LINES_DP)
        ) paint.textSize -= density / 2
        for (button in buttons) {
            val (number, title) = button.text.split(" ", limit = 2)
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX, paint.textSize)
            button.text = SpannableString("$number\t$title").apply {
                setSpan(LeadingMarginSpan.Standard(0, indent()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(TabStopSpan.Standard(indent()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(getColor(R.color.accent)), 0, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** [resume] — вернуться к начатому черновику (в том числе когда система выгрузила
     *  приложение и экран создаётся заново). Иначе открывается запись из списка или новая, а
     *  чужой несохранённый черновик сначала уходит в список, чтобы не пропасть. */
    private fun openDraft(resume: Boolean) {
        if (resume && RouteDraftStore.currentOrRestore(this) != null) return
        val routeId = intent.getLongExtra(EXTRA_ROUTE_ID, -1L).takeIf { it != -1L }
        val pending = RouteDraftStore.pending(this)
        if (pending != null && pending.id != routeId) RoutesStore.save(this, pending)
        if (pending != null && pending.id == routeId) {
            RouteDraftStore.currentOrRestore(this)
            return
        }
        RouteDraftStore.close(this)
        val now = System.currentTimeMillis()
        RouteDraftStore.open(routeId?.let { RoutesStore.find(this, it) } ?: RouteEntry(id = now, dateMillis = now))
    }

    /** Дату меняют в разделе "Время и направление". */
    override fun onResume() {
        super.onResume()
        showTitle()
        showMarks()
        RestAlarm.update(this)
        offerRestAlarm()
    }

    /** Галочка в углу кнопки: в разделе всё вписано. */
    private fun showMarks() {
        val filled = TripCheck.filled(RouteDraftStore.draft ?: return)
        val space = (5 * resources.displayMetrics.density).toInt()
        for ((section, id) in CHECKED) findViewById<Button>(id).apply {
            foreground = if (section !in filled) null else LayerDrawable(arrayOf(getDrawable(R.drawable.ic_check))).apply {
                setLayerGravity(0, Gravity.TOP or Gravity.END)
                setLayerInset(0, 0, space, space, 0)
            }
            contentDescription = if (section in filled) "$text, заполнено" else null
        }
    }

    /** Один раз, когда отдых в обороте впервые посчитан. */
    private fun offerRestAlarm() {
        if (RestAlarm.isOn(this) != null) return
        val signal = RestAlarm.next(this) ?: return
        AlertDialog.Builder(this).setTitle("Сигнал о конце отдыха")
            .setMessage("Отдых 100 % в пункте оборота закончится ${MonthSummary.dayAndTime(signal.end)} по Москве. Подать сигнал за ${RestReport.SIGNAL_BEFORE} минут, ${MonthSummary.dayAndTime(signal.at)}?\n\n" +
                "Дальше программа будет подавать его после каждой поездки в пункт оборота. Выключить можно в разделе «Отдых».")
            .setPositiveButton("Да") { _, _ ->
                RestAlarm.set(this, true)
                if (!RestAlarm.canNotify(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            .setNegativeButton("Нет") { _, _ -> RestAlarm.set(this, false) }
            .show()
    }

    override fun onStop() {
        super.onStop()
        voice.stop()
    }

    private fun sayTrip() = voice.listen("Говорите", VoiceTripReview.HINT, words = VoiceTrip.WORDS) { said ->
        val trip = RouteDraftStore.draft ?: return@listen
        VoiceTripReview(this, trip, VoiceTrip.parse(said, trip, ChoiceList.DEPOTS.options(this, ""), LocomotiveTable.SERIES), said) { RouteDraftStore.update(this, it) }.show()
    }

    /** Перед сохранением показывает, чего не хватает; нажатие на строку открывает нужный раздел. */
    private fun saveWithCheck() {
        val problems = TripCheck.problems(RouteDraftStore.draft ?: return)
        if (problems.isEmpty()) return saveAndClose()
        AlertDialog.Builder(this).setTitle("Проверьте. Чтобы исправить, нажмите на строку")
            .setItems(problems.map { "• ${it.text}" }.toTypedArray()) { _, which ->
                val button = CHECKED.getValue(problems[which].section)
                startActivity(Intent(this, SECTIONS.first { it.first == button }.second))
            }
            .setPositiveButton("Сохранить так") { _, _ -> saveAndClose() }
            .setNegativeButton("Вернуться", null)
            .show()
    }

    private fun saveAndClose() {
        RouteDraftStore.draft?.let { RoutesStore.save(this, it) }
        RouteDraftStore.close(this)
        RestAlarm.update(this)
        finish()
    }

    private fun closeWithCheck() {
        if (!RouteDraftStore.hasChanges) {
            RouteDraftStore.close(this)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setMessage("Сохранить изменения в маршруте?")
            .setPositiveButton("Сохранить") { _, _ -> saveWithCheck() }
            .setNegativeButton("Не сохранять") { _, _ ->
                RouteDraftStore.close(this)
                RestAlarm.update(this)
                finish()
            }
            .setNeutralButton("Отмена", null)
            .show()
    }

    private fun confirmDelete() {
        val draft = RouteDraftStore.draft ?: return
        AlertDialog.Builder(this)
            .setMessage("Удалить маршрут от ${dateFormat.format(draft.dateMillis)}? Ещё ${RoutesStore.TRASH_DAYS} дней его можно будет вернуть: «Маршруты» → «Корзина».")
            .setPositiveButton("Удалить") { _, _ ->
                RoutesStore.moveToTrash(this, draft.id)
                RouteDraftStore.close(this)
                RestAlarm.update(this)
                finish()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showTitle() {
        val draft = RouteDraftStore.draft ?: return
        val name = if (RoutesStore.find(this, draft.id) != null) "Маршрут" else "Новый маршрут"
        findViewById<TextView>(R.id.reHeaderText).text = "$name от ${dateFormat.format(draft.dateMillis)}"
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }
}
