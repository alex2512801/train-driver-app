package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.TabStopSpan
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore

/**
 * "Новый маршрут" / редактирование записи — ХАБ приложения "Маршруты" (не одна длинная форма,
 * машинист явно попросил "чтобы это все было вот по этим, как по кнопкам отдельно было").
 * Дата + разделы (Общие данные/Электроэнергия/Следование пассажиром/Информация о следовании и др.),
 * каждая — свой Activity; все вместе редактируют один черновик в RouteDraftStore (см.
 * doc-комментарий там же в RouteEntry.kt), "Сохранить" записывает его в RoutesStore.
 *
 * Открывается без EXTRA_ROUTE_ID для новой записи (прямо со стартового экрана приложения,
 * кнопка "Новый маршрут"), с ним — для редактирования уже существующей (из списка в
 * RoutesActivity).
 */
class RouteEntryActivity : AppCompatActivity() {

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
        private val SECTIONS = listOf(
            R.id.reTabPriemkaButton to RoutePriemkaActivity::class.java,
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

    private val dateFormat = MoscowTime.format("dd.MM.yyyy")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        setContentView(R.layout.activity_route_entry)
        hideSystemUi()

        openDraft(savedInstanceState != null || intent.getBooleanExtra(EXTRA_RESUME_DRAFT, false))
        val draft = RouteDraftStore.draft ?: run { finish(); return }

        if (RoutesStore.find(this, draft.id) != null) {
            findViewById<TextView>(R.id.reHeaderText).text = "Маршрут от ${dateFormat.format(draft.dateMillis)}"
            findViewById<Button>(R.id.reDeleteButton).visibility = View.VISIBLE
        }

        refreshDateText()

        findViewById<Button>(R.id.reDatePrev).setOnClickListener { shiftDate(-1) }
        findViewById<Button>(R.id.reDateNext).setOnClickListener { shiftDate(1) }
        findViewById<Button>(R.id.reDateToday).setOnClickListener { setDate(System.currentTimeMillis()) }
        findViewById<Button>(R.id.reDateText).setOnClickListener {
            RouteDraftStore.draft?.let { DateChooser.show(this, it.dateMillis, ::setDate) }
        }

        for ((id, screen) in SECTIONS) findViewById<Button>(id).setOnClickListener { startActivity(Intent(this, screen)) }
        alignTitles(SECTIONS.map { findViewById(it.first) })

        findViewById<Button>(R.id.reSaveButton).setOnClickListener { saveAndClose() }
        findViewById<Button>(R.id.reDeleteButton).setOnClickListener { confirmDelete() }
        findViewById<Button>(R.id.reCloseButton).setOnClickListener { closeWithCheck() }
        onBackPressedDispatcher.addCallback(this) { closeWithCheck() }
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_OPEN_DOCUMENTS, false)) startActivity(Intent(this, RouteDocumentsActivity::class.java))
    }

    /** "4. Информация о следовании": номер стоит отдельно, а перенесённые слова начинаются под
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

    /** Дату можно поменять и в разделе "Общие данные". */
    override fun onResume() {
        super.onResume()
        refreshDateText()
    }

    private fun saveAndClose() {
        RouteDraftStore.draft?.let { RoutesStore.save(this, it) }
        RouteDraftStore.close(this)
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
            .setPositiveButton("Сохранить") { _, _ -> saveAndClose() }
            .setNegativeButton("Не сохранять") { _, _ ->
                RouteDraftStore.close(this)
                finish()
            }
            .setNeutralButton("Отмена", null)
            .show()
    }

    private fun confirmDelete() {
        val draft = RouteDraftStore.draft ?: return
        AlertDialog.Builder(this)
            .setMessage("Удалить маршрут от ${dateFormat.format(draft.dateMillis)}? Вернуть его будет нельзя.")
            .setPositiveButton("Удалить") { _, _ ->
                RoutesStore.delete(this, draft.id)
                RouteDraftStore.close(this)
                finish()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun refreshDateText() {
        findViewById<Button>(R.id.reDateText).text = DateChooser.label(RouteDraftStore.draft?.dateMillis ?: System.currentTimeMillis())
    }

    private fun shiftDate(days: Int) {
        RouteDraftStore.draft?.let { setDate(MoscowTime.shiftDays(it.dateMillis, days)) }
    }

    private fun setDate(millis: Long) {
        val draft = RouteDraftStore.draft ?: return
        RouteDraftStore.update(this, draft.copy(dateMillis = millis))
        refreshDateText()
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
