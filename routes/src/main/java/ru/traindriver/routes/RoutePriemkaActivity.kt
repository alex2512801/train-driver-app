package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.BrakePlace
import ru.traindriver.routes.route.BrakePlaceStore
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RouteWorkbook

/**
 * Раздел 1 "Время и направление": дата, явка и сдача, откуда и куда, окончание поездки. Читает и
 * дописывает RouteDraftStore.draft; в RoutesStore черновик записывает только кнопка "Сохранить"
 * на хабе, RouteEntryActivity. Электровоз с поездом — в [RouteTrainActivity].
 */
class RoutePriemkaActivity : KeypadEntryActivity() {

    private var branch = ""
    private var atHome: Boolean? = null
    private var dateMillis = 0L
    private lateinit var draft: RouteEntry
    private lateinit var fromStation: StationButton
    private lateinit var toStation: StationButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_priemka)

        draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        dateMillis = draft.dateMillis
        branch = draft.branch
        atHome = draft.atHome

        val routeNumber = input(R.id.rpRouteNumberInput, draft.routeNumber)
        val yavka = timeRow(R.id.rpYavkaRow, "Явка", draft.yavka)
        val priemkaStart = timeRow(R.id.rpPriemkaStartRow, "Начало приёмки", draft.priemkaStart)
        val priemkaEnd = timeRow(R.id.rpPriemkaEndRow, "Окончание приёмки", draft.priemkaEnd)
        val sdachaPrevCrew = timeRow(R.id.rpSdachaPrevCrewRow, "Сдача предыдущей бригады", draft.sdachaPrevCrew)
        val kpVyhod = timeRow(R.id.rpKpVyhodRow, "Выход КП", draft.kpVyhod)
        val kpZahod = timeRow(R.id.rpKpZahodRow, "Заход КП", draft.kpZahod)
        val sdachaStart = timeRow(R.id.rpSdachaStartRow, "Начало сдачи локомотива", draft.sdachaStart)
        val sdachaEnd = timeRow(R.id.rpSdachaEndRow, "Окончание сдачи локомотива", draft.sdachaEnd)
        val sdachaFinal = timeRow(R.id.rpSdachaFinalRow, "Сдача", draft.sdachaFinal)

        fromStation = StationButton(findViewById(R.id.rpFromStationButton), "Откуда", draft.fromStation, PLACE_HINT) { onRouteChanged() }
        toStation = StationButton(findViewById(R.id.rpToStationButton), "Куда", draft.toStation, PLACE_HINT) { onRouteChanged() }

        findViewById<Button>(R.id.rpDatePrev).setOnClickListener { setDate(MoscowTime.shiftDays(dateMillis, -1)) }
        findViewById<Button>(R.id.rpDateNext).setOnClickListener { setDate(MoscowTime.shiftDays(dateMillis, 1)) }
        findViewById<Button>(R.id.rpDateText).setOnClickListener { DateChooser.show(this, dateMillis) { setDate(it) } }
        findViewById<Button>(R.id.rpBranchButton).setOnClickListener { chooseBranch() }
        findViewById<Button>(R.id.rpAtHomeButton).setOnClickListener {
            val byStation = RouteWorkbook.arrivesHome(withRoute(draft))
            val chosen = !(atHome ?: byStation)
            atHome = if (chosen == byStation) null else chosen
            refreshAtHome()
        }
        setDate(dateMillis)
        refreshAtHome()
        refreshDirection()

        // Порядок стрелок — как строки на экране.
        bindKeypad(
            listOf(InputSpec(routeNumber, 10)) +
                listOf(yavka, priemkaStart, priemkaEnd, sdachaPrevCrew, kpVyhod, kpZahod, sdachaStart, sdachaEnd, sdachaFinal).flatMap { it.specs() }
        )

        findViewById<Button>(R.id.rpDoneButton).setOnClickListener { finish() }
        autosave { current ->
            BrakePlace.fill(BrakePlaceStore.load(this), current, withRoute(current)).copy(
                dateMillis = dateMillis,
                routeNumber = routeNumber.text.toString(),
                yavka = yavka.value,
                priemkaStart = priemkaStart.value,
                priemkaEnd = priemkaEnd.value,
                sdachaPrevCrew = sdachaPrevCrew.value,
                kpVyhod = kpVyhod.value,
                kpZahod = kpZahod.value,
                sdachaStart = sdachaStart.value,
                sdachaEnd = sdachaEnd.value,
                sdachaFinal = sdachaFinal.value,
                atHome = atHome
            )
        }
    }

    private fun withRoute(entry: RouteEntry): RouteEntry {
        val route = entry.copy(fromStation = fromStation.value, toStation = toStation.value, branch = branch)
        return route.copy(direction = if (route.isEven() == false) Direction.ODD else Direction.EVEN)
    }

    /** От этого зависит отдых: дома — по 2,61 и минимальный, в обороте — 50-100 %. */
    private fun refreshAtHome() {
        val home = atHome ?: RouteWorkbook.arrivesHome(withRoute(draft))
        findViewById<Button>(R.id.rpAtHomeButton).text = (if (home) "Да, поездка окончена" else "Нет, пункт оборота")
        findViewById<TextView>(R.id.rpAtHomeHint).text =
            (if (atHome == null) "Определено по станции прибытия, нажмите, чтобы поменять. " else "Отмечено вами. ") +
                (if (home) "Отдых считается домашний: 2,61 и минимальный." else "Отдых считается в обороте: 50–100 %.")
    }

    private fun setDate(millis: Long) {
        dateMillis = millis
        findViewById<Button>(R.id.rpDateText).text = DateChooser.label(millis)
    }

    /** Километры после Карымской на востоке и на юге одинаковые, поэтому про такой спрашиваем сразу. */
    private fun onRouteChanged() {
        refreshAtHome()
        refreshDirection()
        if (branch.isBlank() && withRoute(draft).needsBranchChoice()) chooseBranch()
    }

    private fun chooseBranch() {
        val branches = arrayOf(LineStations.BRANCH_EAST, LineStations.BRANCH_SOUTH)
        AlertDialog.Builder(this).setTitle("На каком направлении?")
            .setItems(branches) { _, which ->
                branch = branches[which]
                refreshDirection()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Чётное или нечётное определяется само. Восток или юг — тоже, если станция уже на ветке;
     *  иначе (до Карымской или по километрам) выбирает машинист. */
    private fun refreshDirection() {
        val route = withRoute(draft)
        findViewById<TextView>(R.id.rpDirectionText).text = "Направление: " + when (route.isEven()) {
            true -> "чётное"
            false -> "нечётное"
            null -> "—"
        }
        val known = route.routeBranch()
        findViewById<Button>(R.id.rpBranchButton).apply {
            isEnabled = known == null
            text = known ?: "${branch.ifBlank { if (route.needsBranchChoice()) "Выберите: восток или юг" else "Выбрать" }}  ▾"
        }
    }

    private fun input(id: Int, saved: String): EditText = findViewById<EditText>(id).apply { setText(saved) }

    private fun timeRow(containerId: Int, label: String, saved: String): TimeField {
        val container = findViewById<LinearLayout>(containerId)
        val row = LayoutInflater.from(this).inflate(R.layout.row_time_field, container, false)
        container.addView(row)
        row.findViewById<TextView>(R.id.timeFieldLabel).text = label
        return TimeField(row, R.id.timeFieldHour, R.id.timeFieldMinute).apply { value = saved }
    }

    private companion object {
        const val PLACE_HINT = "Станция или километр"
    }
}
