package ru.traindriver.routes

import android.app.DatePickerDialog
import android.content.Context
import ru.traindriver.routes.route.MoscowTime
import java.util.Calendar

/** Календарь для выбора дня, месяца и года — чтобы до старой поездки не листать по одному дню. */
object DateChooser {
    fun show(context: Context, millis: Long, onPicked: (Long) -> Unit) {
        val date = MoscowTime.calendar(millis)
        DatePickerDialog(
            context, { _, year, month, day -> onPicked(MoscowTime.withDate(millis, year, month, day)) },
            date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun label(millis: Long): String = "${MoscowTime.format("dd.MM.yyyy").format(millis)}  ▾"
}
