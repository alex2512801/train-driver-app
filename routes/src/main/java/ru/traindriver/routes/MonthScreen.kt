package ru.traindriver.routes

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.RoutesStore

/** Общее у разделов "Отработанное время" и "Отдых": их открывают и из поездки, и из папки месяца, а
 *  месяц листают стрелками. */
object MonthScreen {
    const val EXTRA_MONTH = "month"

    /** Поездка, из которой открыли раздел; null — открыли из папки месяца. */
    fun trip(context: Context, intent: Intent): RouteEntry? =
        if (intent.hasExtra(EXTRA_MONTH)) null else RouteDraftStore.currentOrRestore(context)

    /** Все поездки; [trip] — такой, какой она заполнена сейчас, даже если ещё не сохранена. */
    fun routes(context: Context, trip: RouteEntry?): List<RouteEntry> {
        val saved = RoutesStore.loadAll(context)
        return if (trip == null) saved else saved.filter { it.id != trip.id } + trip
    }

    fun bind(activity: AppCompatActivity, month: () -> String, show: (String) -> Unit) {
        fun title() {
            activity.findViewById<TextView>(R.id.msMonthText).text = month().let { "${MonthSplit.title(it)} ${it.take(4)}" }
        }
        fun move(step: Int) {
            val (year, number) = month().split("-").map { it.toInt() }
            val index = year * 12 + number - 1 + step
            show("%04d-%02d".format(index / 12, index % 12 + 1))
            title()
        }
        activity.findViewById<Button>(R.id.msPrevButton).setOnClickListener { move(-1) }
        activity.findViewById<Button>(R.id.msNextButton).setOnClickListener { move(1) }
        activity.findViewById<View>(R.id.msDoneButton).setOnClickListener { activity.finish() }
        title()
    }
}
