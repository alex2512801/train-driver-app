package ru.traindriver.routes

import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.ChoiceList

/** Кнопка-поле: показывает выбранное значение, по нажатию открывает список. */
class ChoiceButton(
    private val button: Button,
    var list: ChoiceList,
    initial: String,
    private val hint: String = "Выбрать",
    /** Поле, которое заполняют сразу после выбора (прибор -> его номер). */
    private val next: EditText? = null,
    private val onChange: (String) -> Unit = {}
) {

    var value: String = list.format(initial)
        private set

    init {
        refresh()
        button.setOnClickListener { showList() }
    }

    private fun set(newValue: String) {
        value = newValue
        refresh()
        onChange(newValue)
        if (newValue.isNotEmpty()) next?.requestFocus()
    }

    /** Значение, прочитанное с фото; курсор никуда не переходит. */
    fun fill(newValue: String) {
        value = newValue
        refresh()
        onChange(newValue)
    }

    private fun refresh() {
        button.text = "${value.ifBlank { hint }}  ▾"
    }

    private fun showList() {
        // Чтобы цифры после выбора не попали в поле, которое заполняли до него.
        button.rootView.findFocus()?.clearFocus()
        val options = list.options(button.context, value)
        if (options.isEmpty()) {
            askOwn()
            return
        }
        AlertDialog.Builder(button.context)
            .setTitle(list.title)
            .setSingleChoiceItems((options + "Другой…").toTypedArray(), options.indexOf(value)) { dialog, which ->
                dialog.dismiss()
                if (which < options.size) set(options[which]) else askOwn()
            }
            .setNeutralButton("Очистить") { _, _ -> set("") }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun askOwn() {
        val input = EditText(button.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or list.capitalization
            maxLines = 1
        }
        val margin = (16 * button.resources.displayMetrics.density).toInt()
        val content = LinearLayout(button.context).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(margin, 0, margin, margin / 2) })
        }
        fun add() {
            val own = list.format(input.text.toString())
            if (own.isNotEmpty()) {
                list.remember(button.context, own)
                set(own)
            }
        }
        val dialog = AlertDialog.Builder(button.context)
            .setTitle("${list.title}: вписать")
            .setView(content)
            .setPositiveButton("Добавить") { _, _ -> add() }
            .setNegativeButton("Отмена", null)
            .create()
        dialog.showWithLetters(content, input) {
            dialog.dismiss()
            add()
        }
    }
}
