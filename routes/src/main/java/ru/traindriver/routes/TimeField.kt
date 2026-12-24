package ru.traindriver.routes

import android.view.View
import android.widget.EditText
import ru.traindriver.routes.route.KeypadEntryActivity.InputSpec

/** Пара полей "часы : минуты" как одно время "ЧЧ:ММ" ("" — не заполнено). */
class TimeField(val hour: EditText, val minute: EditText) {

    constructor(root: View, hourId: Int, minuteId: Int) : this(root.findViewById(hourId), root.findViewById(minuteId))

    var value: String
        get() {
            val h = hour.text.toString()
            val m = minute.text.toString()
            if (h.isBlank() && m.isBlank()) return ""
            return "%02d:%02d".format((h.toIntOrNull() ?: 0).coerceIn(0, 23), (m.toIntOrNull() ?: 0).coerceIn(0, 59))
        }
        set(time) {
            val parts = time.split(":")
            hour.setText(parts.getOrNull(0) ?: "")
            minute.setText(parts.getOrNull(1) ?: "")
        }

    fun specs() = listOf(InputSpec(hour, 2, 23), InputSpec(minute, 2, 59))
}
