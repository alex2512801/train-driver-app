package ru.traindriver.routes

import android.text.InputType
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.ChoiceList

/** Кнопка-поле: показывает выбранное значение, по нажатию открывает список. */
class ChoiceButton(
    private val button: Button,
    private val list: ChoiceList,
    initial: String,
    private val hint: String = "Выбрать",
    /** Поле, которое заполняют сразу после выбора (прибор -> его номер). */
    private val next: EditText? = null
) {

    var value: String = initial
        private set

    init {
        refresh()
        button.setOnClickListener { showList() }
    }

    private fun set(newValue: String) {
        value = newValue
        refresh()
        if (newValue.isNotEmpty()) next?.requestFocus()
    }

    private fun refresh() {
        button.text = "${value.ifBlank { hint }}  ▾"
    }

    private fun showList() {
        // Чтобы цифры после выбора не попали в поле, которое заполняли до него.
        button.rootView.findFocus()?.clearFocus()
        val options = list.options(button.context, value)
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
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            maxLines = 1
        }
        AlertDialog.Builder(button.context)
            .setTitle("${list.title}: своё название")
            .setView(input)
            .setPositiveButton("Добавить") { _, _ ->
                val own = input.text.toString().trim()
                if (own.isNotEmpty()) {
                    list.remember(button.context, own)
                    set(own)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
