package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore

/**
 * "Новый маршрут" / редактирование записи — ХАБ приложения "Маршруты" (не одна длинная форма,
 * машинист явно попросил "чтобы это все было вот по этим, как по кнопкам отдельно было").
 * Дата + 4 кнопки-вкладки (Приёмка/Электроэнергия/В пути следования/Следование пассажиром),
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
    }

    private var routeId: Long? = null
    private val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        setContentView(R.layout.activity_route_entry)
        hideSystemUi()

        routeId = intent.getLongExtra(EXTRA_ROUTE_ID, -1L).takeIf { it != -1L }

        // onCreate выполняется только один раз за время жизни хаба — переходы на вкладки и
        // обратно возвращаются через onResume, а не пересоздают эту Activity (ориентация
        // зафиксирована, поворот её тоже не пересоздаёт), так что черновик достаточно
        // инициализировать здесь один раз.
        RouteDraftStore.draft = routeId?.let { RoutesStore.find(this, it) }
            ?: RouteEntry(id = System.currentTimeMillis(), dateMillis = System.currentTimeMillis())

        if (routeId != null) {
            findViewById<TextView>(R.id.reHeaderText).text = "Маршрут от ${dateFormat.format(RouteDraftStore.draft!!.dateMillis)}"
            findViewById<Button>(R.id.reDeleteButton).visibility = View.VISIBLE
        }

        refreshDateText()

        findViewById<Button>(R.id.reDatePrev).setOnClickListener { shiftDate(-1) }
        findViewById<Button>(R.id.reDateNext).setOnClickListener { shiftDate(1) }
        findViewById<Button>(R.id.reDateToday).setOnClickListener {
            RouteDraftStore.draft = RouteDraftStore.draft?.copy(dateMillis = System.currentTimeMillis())
            refreshDateText()
        }

        findViewById<Button>(R.id.reTabPriemkaButton).setOnClickListener { startActivity(Intent(this, RoutePriemkaActivity::class.java)) }
        findViewById<Button>(R.id.reTabEnergyButton).setOnClickListener { startActivity(Intent(this, RouteEnergyActivity::class.java)) }
        findViewById<Button>(R.id.reTabJourneyButton).setOnClickListener { startActivity(Intent(this, RouteJourneyActivity::class.java)) }
        findViewById<Button>(R.id.reTabPassengerButton).setOnClickListener { startActivity(Intent(this, RoutePassengerActivity::class.java)) }
        findViewById<Button>(R.id.reTabSpravkaButton).setOnClickListener { startActivity(Intent(this, RouteSpravkaActivity::class.java)) }
        findViewById<Button>(R.id.reTabPrintButton).setOnClickListener { startActivity(Intent(this, RoutePrintActivity::class.java)) }

        findViewById<Button>(R.id.reSaveButton).setOnClickListener {
            RouteDraftStore.draft?.let { RoutesStore.save(this, it) }
            RouteDraftStore.draft = null
            finish()
        }
        findViewById<Button>(R.id.reDeleteButton).setOnClickListener {
            routeId?.let { RoutesStore.delete(this, it) }
            RouteDraftStore.draft = null
            finish()
        }
        findViewById<Button>(R.id.reCloseButton).setOnClickListener {
            RouteDraftStore.draft = null
            finish()
        }
    }

    private fun refreshDateText() {
        findViewById<TextView>(R.id.reDateText).text = dateFormat.format(RouteDraftStore.draft?.dateMillis ?: System.currentTimeMillis())
    }

    private fun shiftDate(days: Int) {
        val draft = RouteDraftStore.draft ?: return
        val cal = Calendar.getInstance()
        cal.timeInMillis = draft.dateMillis
        cal.add(Calendar.DAY_OF_MONTH, days)
        RouteDraftStore.draft = draft.copy(dateMillis = cal.timeInMillis)
        refreshDateText()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) RouteDraftStore.draft = null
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
