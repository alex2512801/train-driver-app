package ru.traindriver.routes

import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.LineStations

/** Выбор станции: полный список, а если начать писать — остаются только подходящие. Станцию
 *  не из списка можно вписать, вместо станции можно набрать километр. [allowEntrySignal] — ещё и "вх. станция" (стоянка у входного). */
object StationPicker {

    fun show(context: Context, title: String, allowEntrySignal: Boolean = false, onPicked: (String) -> Unit) {
        val filter = EditText(context).apply {
            hint = "название станции или километр"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            maxLines = 1
        }
        val entrySignal = CheckBox(context).apply { text = "у входного светофора (вх.)" }
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, LineStations.NAMES.toMutableList())
        val list = ListView(context).apply { this.adapter = adapter }
        val padding = (16 * context.resources.displayMetrics.density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(filter)
            if (allowEntrySignal) addView(entrySignal)
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val dialog = AlertDialog.Builder(context).setTitle(title).setView(content)
            .setNeutralButton("Очистить") { _, _ -> onPicked("") }
            .setNegativeButton("Отмена", null)
            .create()
        filter.doAfterTextChanged { typed ->
            adapter.clear()
            adapter.addAll(options(typed.toString()))
        }
        list.setOnItemClickListener { _, _, position, _ ->
            val name = adapter.getItem(position)?.removePrefix(OWN_PREFIX)?.removeSuffix(KM_SUFFIX) ?: return@setOnItemClickListener
            dialog.dismiss()
            onPicked(if (allowEntrySignal && entrySignal.isChecked && name.toIntOrNull() == null) "вх. $name" else name)
        }
        dialog.show()
    }

    private const val OWN_PREFIX = "Вписать: "
    private const val KM_SUFFIX = " км"

    private fun options(typed: String): List<String> {
        val query = typed.trim().removeSuffix("км").trim()
        if (query.toIntOrNull() != null) return listOf(query + KM_SUFFIX)
        val found = LineStations.search(query)
        return if (query.isEmpty() || found.any { it.equals(query, ignoreCase = true) }) found else found + (OWN_PREFIX + query)
    }
}

/** Кнопка-поле с выбором станции. */
class StationButton(private val button: Button, private val title: String, initial: String, private val onChange: () -> Unit = {}) {

    var value: String = initial
        private set

    init {
        refresh()
        button.setOnClickListener {
            button.rootView.findFocus()?.clearFocus()
            StationPicker.show(button.context, title) { picked ->
                value = picked
                refresh()
                onChange()
            }
        }
    }

    private fun refresh() {
        button.text = "${LineStations.label(value).ifBlank { "Выбрать" }}  ▾"
    }
}
