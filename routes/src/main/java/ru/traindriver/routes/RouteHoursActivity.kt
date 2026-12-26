package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.EmmReport.Card
import ru.traindriver.routes.route.EmmReport.Line
import ru.traindriver.routes.route.HourKind
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.MonthHours
import ru.traindriver.routes.route.MonthHoursStore
import ru.traindriver.routes.route.MonthNorm
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.TripTime
import ru.traindriver.routes.route.WorkTime

/** Раздел 15 "Отработанное время": за поездку и за месяц, норма и сколько до неё осталось. */
class RouteHoursActivity : KeypadEntryActivity() {
    companion object {
        const val EXTRA_MONTH = MonthScreen.EXTRA_MONTH
        private const val MAX_HOUR_DIGITS = 3
        private const val LEFT = "Осталось до нормы"
        private const val SHORTAGE = "Недоработка"
        private const val OVERTIME = "Сверхурочные"
    }

    private var trip: RouteEntry? = null
    private lateinit var month: String
    private var routes: List<RouteEntry> = emptyList()
    private val fields = mutableMapOf<HourKind, Pair<EditText, EditText>>()
    private lateinit var normCard: LinearLayout
    private lateinit var normSource: TextView
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_hours)
        trip = MonthScreen.trip(this, intent)
        month = savedInstanceState?.getString(EXTRA_MONTH) ?: intent.getStringExtra(EXTRA_MONTH) ?: trip?.let { MonthSplit.mainMonth(it) } ?: run { finish(); return }
        findViewById<TextView>(R.id.msHeaderText).text = if (trip == null) "Отработанное время" else "15. Отработанное время"
        MonthScreen.bind(this, { month }) { show(it) }
        show(month)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::month.isInitialized) outState.putString(EXTRA_MONTH, month)
    }

    private fun show(month: String) {
        this.month = month
        routes = MonthScreen.routes(this, trip).filter { route -> MonthSplit.part(route, month) != null }.sortedBy { it.dateMillis }
        val saved = MonthHoursStore.load(this, month)
        val hours = MonthHours(month, routes, saved)
        val container = findViewById<LinearLayout>(R.id.msContainer)
        // Фокус со старых полей: иначе клавиатура останется открытой для поля, которого уже нет.
        container.requestFocus()
        container.removeAllViews()
        fields.clear()

        trip?.let { container.addTitle("ЭТА ПОЕЗДКА"); container.addView(container.cardView(tripCard(it), TOTAL)) }

        container.addTitle("НОРМА")
        addField(container, HourKind.NORM, hours, saved)
        normSource = label("", R.color.text_label, 13f)
        container.addView(normSource)
        container.addView(Button(android.view.ContextThemeWrapper(this, R.style.HeaderToggleButton), null, 0, R.style.HeaderToggleButton).apply {
            text = "Обновить норму из интернета"
            tag = "load norm"
            setOnClickListener { loadNorm(byHand = true) }
        }, margins(top = 4, bottom = 8))
        addField(container, HourKind.DISTRACTION, hours, saved)
        normCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(normCard, margins(top = 4))

        container.addTitle("ОТРАБОТАНО ЗА МЕСЯЦ")
        container.addView(container.cardView(Card("", listOf(
            Line("С поездом", WorkTime.format(hours.work)), Line("Пассажиром", WorkTime.format(hours.passenger)),
            Line(TOTAL, WorkTime.format(hours.total)), Line("Ночные", WorkTime.format(hours.night))
        )), TOTAL))
        container.addTitle("В ТОМ ЧИСЛЕ")
        container.addView(label("Бледные цифры посчитаны по поездкам. Впишете свои — будут ваши, очистите поле — вернутся посчитанные.", R.color.text_label, 13f), margins(bottom = 6))
        for (kind in HourKind.values()) if (kind !in fields) addField(container, kind, hours, saved)
        if (hours.heavyWithPassenger > 0) container.addView(label("Тяжеловесный и длинносоставный вместе со следованием пассажиром: ${WorkTime.format(hours.heavyWithPassenger)}", R.color.text_label, 13f))

        if (routes.isNotEmpty()) {
            container.addTitle("ПО ПОЕЗДКАМ")
            val day = MoscowTime.format("dd.MM")
            container.addView(container.cardView(Card("", routes.map { route ->
                val part = MonthSplit.part(route, month)
                val pieces = listOfNotNull(part?.work, part?.passenger).map { WorkTime.format(it) }
                Line(day.format(route.dateMillis) + if (MonthSplit.isSplit(route)) " (переходная)" else "", if (pieces.size == 2) "${pieces.joinToString(" + ")} = ${WorkTime.format(part!!.total!!)}" else pieces.singleOrNull() ?: "")
            }), valueWeight = 3f))
            container.addView(label("С поездом + пассажиром. Время московское, месяц меняется в 18:00.", R.color.text_label, 13f), margins(top = 4))
        }
        refresh()
        bindKeypad(fields.values.flatMap { (hour, minute) -> listOf(InputSpec(hour, MAX_HOUR_DIGITS, duration = true), InputSpec(minute, 2, 59)) }, open = false)
        if (NormLoader.isStale(this, month.take(4).toInt())) loadNorm(byHand = false)
    }

    private fun tripCard(e: RouteEntry): Card {
        fun yes(value: Boolean, name: String) = Line(name, e.workMinutes()?.let { WorkTime.format(it) } ?: "").takeIf { value }
        return Card(MoscowTime.format("dd.MM.yyyy").format(e.dateMillis), listOfNotNull(
            Line("С поездом", e.workMinutes()?.let { WorkTime.format(it) } ?: ""),
            Line("Пассажиром", WorkTime.format(e.passengerMinutes() ?: 0)),
            Line(TOTAL, TripTime.totalMinutes(e)?.let { WorkTime.format(it) } ?: ""),
            Line("Ночные", WorkTime.format(TripTime.nightMinutes(e))),
            yes(TripTime.isHeavyOrLong(e), HourKind.HEAVY.title),
            yes(TripTime.shoulder(e) == TripTime.Shoulder.OVER_250, HourKind.OVER_250.title),
            yes(TripTime.shoulder(e) == TripTime.Shoulder.OVER_350, HourKind.OVER_350.title),
            yes(TripTime.isReserve(e), HourKind.RESERVE.title),
            MonthSplit.label(e)?.let { Line("Переходная", it) }
        ))
    }

    private fun addField(container: LinearLayout, kind: HourKind, hours: MonthHours, saved: Map<HourKind, Int>) {
        val root = LayoutInflater.from(this).inflate(R.layout.row_hours, container, false)
        container.addView(root)
        root.tag = kind.name
        root.findViewById<TextView>(R.id.hoursLabel).text = kind.title
        val hour = root.findViewById<EditText>(R.id.hoursHour)
        val minute = root.findViewById<EditText>(R.id.hoursMinute)
        setHints(hour, minute, hours.counted(kind))
        saved[kind]?.let {
            hour.setText("${it / 60}")
            minute.setText("%02d".format(it % 60))
        }
        fields[kind] = hour to minute
        for (field in listOf(hour, minute)) field.doAfterTextChanged {
            MonthHoursStore.save(this, month, manual())
            refresh()
        }
    }

    private fun setHints(hour: EditText, minute: EditText, counted: Int?) {
        hour.hint = counted?.let { "${it / 60}" } ?: "0"
        minute.hint = "%02d".format((counted ?: 0) % 60)
    }

    private fun manual(): Map<HourKind, Int> = fields.mapNotNull { (kind, pair) ->
        val (hour, minute) = pair.first.text.toString() to pair.second.text.toString()
        if (hour.isEmpty() && minute.isEmpty()) null else kind to (hour.toIntOrNull() ?: 0) * 60 + (minute.toIntOrNull() ?: 0)
    }.toMap()

    /** Всё, что зависит от вписанного. */
    private fun refresh() {
        val hours = MonthHours(month, routes, manual())
        fun time(minutes: Int?) = minutes?.let { WorkTime.format(it) } ?: ""
        val left = hours.left
        // Месяц ещё идёт — "осталось", уже кончился — "недоработка".
        val under = if (month < MonthSplit.mainMonth(RouteEntry(id = 0, dateMillis = System.currentTimeMillis()))) SHORTAGE else LEFT
        normCard.removeAllViews()
        normCard.addView(normCard.cardView(Card("", listOfNotNull(
            Line("Индивидуальная норма", time(hours.individualNorm)), Line("Отработано", time(hours.total)),
            left?.let { Line(if (it >= 0) under else OVERTIME, time(kotlin.math.abs(it))) }
        )), if ((left ?: 0) >= 0) under else OVERTIME))
        val year = month.take(4).toInt()
        normSource.text = when {
            loading -> "Загружаю норму на $year год…"
            MonthNorm.minutes(month) == null -> "Нормы на $year год пока нет: загрузите из интернета или впишите."
            year in MonthNorm.loaded -> "Из интернета: производственный календарь на $year год, 40 часов в неделю."
            else -> "Производственный календарь на $year год, 40 часов в неделю."
        }
    }

    private fun loadNorm(byHand: Boolean) {
        if (loading) return
        loading = true
        refresh()
        val year = month.take(4).toInt()
        NormLoader.load(this, year) { problem ->
            loading = false
            if (isDestroyed) return@load
            fields[HourKind.NORM]?.let { (hour, minute) -> setHints(hour, minute, MonthNorm.minutes(month)) }
            refresh()
            if (byHand) androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(if (problem == null) "Норма на $year год обновлена." else "Норма не загрузилась: $problem.")
                .setPositiveButton("Понятно", null).show()
        }
    }
}

private const val TOTAL = "Всего"
