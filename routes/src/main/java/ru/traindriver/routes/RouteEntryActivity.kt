package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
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
 * Дата + разделы (Общие данные/Энергия/Следование пассажиром/Информация о следовании и др.),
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

        findViewById<Button>(R.id.reTabPriemkaButton).setOnClickListener { startActivity(Intent(this, RoutePriemkaActivity::class.java)) }
        findViewById<Button>(R.id.reTabEnergyButton).setOnClickListener { startActivity(Intent(this, RouteEnergyActivity::class.java)) }
        findViewById<Button>(R.id.reTabJourneyButton).setOnClickListener { startActivity(Intent(this, RouteJourneyActivity::class.java)) }
        findViewById<Button>(R.id.reTabPassengerButton).setOnClickListener { startActivity(Intent(this, RoutePassengerActivity::class.java)) }
        findViewById<Button>(R.id.reTabOrdersButton).setOnClickListener { startActivity(Intent(this, RouteOrdersActivity::class.java)) }
        findViewById<Button>(R.id.reTabTractionButton).setOnClickListener { startActivity(Intent(this, RouteTractionActivity::class.java)) }
        findViewById<Button>(R.id.reTabManeuversButton).setOnClickListener { startActivity(Intent(this, RouteManeuversActivity::class.java)) }
        findViewById<Button>(R.id.reTabBrakesButton).setOnClickListener { startActivity(Intent(this, RouteBrakesActivity::class.java)) }
        findViewById<Button>(R.id.reTabDocumentsButton).setOnClickListener { startActivity(Intent(this, RouteDocumentsActivity::class.java)) }
        findViewById<Button>(R.id.reTabSpravkaButton).setOnClickListener { startActivity(Intent(this, RouteSpravkaActivity::class.java)) }
        findViewById<Button>(R.id.reTabRestrictionsButton).setOnClickListener { startActivity(Intent(this, RouteRestrictionsActivity::class.java)) }
        findViewById<Button>(R.id.reTabCalcButton).setOnClickListener { startActivity(Intent(this, RouteCalcActivity::class.java)) }
        findViewById<Button>(R.id.reTabPrintButton).setOnClickListener { startActivity(Intent(this, RoutePrintActivity::class.java)) }

        findViewById<Button>(R.id.reSaveButton).setOnClickListener { saveAndClose() }
        findViewById<Button>(R.id.reDeleteButton).setOnClickListener { confirmDelete() }
        findViewById<Button>(R.id.reCloseButton).setOnClickListener { closeWithCheck() }
        onBackPressedDispatcher.addCallback(this) { closeWithCheck() }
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
