package ru.traindriver.routes

import android.content.Context
import android.content.ContextWrapper
import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.RoutesStore
import ru.traindriver.routes.route.VoiceKind
import ru.traindriver.routes.route.VoiceNumber
import ru.traindriver.routes.route.VoicePhrase
import ru.traindriver.routes.route.VoiceText
import ru.traindriver.routes.route.VoiceTrip

/** Экран, на котором можно диктовать. */
interface VoiceHost {
    val voice: VoiceInput
}

/** Диктовка экрана, которому принадлежит окно; null — экран её не включает. */
fun Context.findVoice(): VoiceInput? {
    var context: Context? = this
    while (context != null) {
        if (context is VoiceHost) return context.voice
        context = (context as? ContextWrapper)?.baseContext
    }
    return null
}

/** Что диктуют в поле — по тому, какие буквы оно просит. */
fun EditText.voiceKind(): VoiceKind = when {
    inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT -> VoiceKind.NUMBER
    inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0 -> VoiceKind.CODE
    inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0 -> VoiceKind.NAME
    else -> VoiceKind.TEXT
}

/** Продиктовать в поле с буквами. Комментарий дописывается к набранному, остальное заменяет его. */
fun VoiceInput.fill(field: EditText, kind: VoiceKind) {
    fun set(text: String) {
        field.setText(text)
        field.setSelection(field.text.length)
    }
    when (kind) {
        VoiceKind.NUMBER -> listen("Скажите число", "Можно по одной цифре, можно целиком", words = VoiceNumber.WORDS, show = { VoiceNumber.digits(it) }) { said ->
            VoiceNumber.digits(said).let { if (it.isEmpty()) notUnderstood(field.context, said) else set(it) }
        }
        VoiceKind.CODE -> listen(
            "Скажите номер", "Например: «эм двести семьдесят три» или «сто четырнадцатый путь»", words = VoiceText.CODE_WORDS,
            isComplete = { said -> VoiceText.code(said).any { it.isDigit() } }, show = VoiceText::code
        ) { said -> VoiceText.code(said).let { if (it.isEmpty()) notUnderstood(field.context, said) else set(it) } }
        VoiceKind.NAME -> listen("Скажите фамилию", "Слушаю…", isComplete = { it.isNotBlank() }, show = VoiceText::name) { said ->
            val heard = VoiceText.name(said)
            val known = VoicePhrase.similar(heard, knownNames(field.context))
            // Редких фамилий распознаватель не знает: предлагаем похожие из прежних поездок.
            if (known.isEmpty()) set(heard) else choose(field.context, "Кто это?", known, heard, ::set)
        }
        VoiceKind.STATION -> listen("Скажите место", "Станция или километр. Например: «Могзон», «входной Новая», «шесть тысяч сто девяносто пять»", words = VoiceTrip.PLACE_WORDS, isComplete = {
            VoiceText.place(it).let { place -> place.station != null || (place.km?.length ?: 0) >= KM_DIGITS }
        }) { said ->
            val place = VoiceText.place(said)
            val station = place.station
            when {
                place.km != null -> set(place.km)
                station == null -> notUnderstood(field.context, said)
                station.sure -> set(place.text(station.nearest.first()))
                else -> choose(field.context, "Какая станция?", station.nearest, station.heard) { set(place.text(it)) }
            }
        }
        VoiceKind.TEXT -> listen("Говорите", "Слушаю… Когда закончите, нажмите «Готово».", show = VoiceText::prose) { said ->
            val from = minOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
            val to = maxOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
            val before = field.text.take(from).trimEnd()
            val text = VoiceText.prose(said).let { if (before.isEmpty() || before.last() in ".!?") it.replaceFirstChar { c -> c.uppercase() } else it }
            val start = if (from > 0 && !field.text[from - 1].isWhitespace()) " " else ""
            val end = if (to < field.text.length && !field.text[to].isWhitespace()) " " else ""
            field.text.replace(from, to, start + text + end)
        }
    }
}

internal fun knownNames(context: Context): Set<String> {
    val trips = RoutesStore.loadAll(context)
    return (trips.flatMap { listOf(it.handoverName, it.receiverName, it.assistantDriver) + it.orders.flatMap { order -> order.confirmers } } +
        ChoiceList.ASSISTANTS.options(context, "")).map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

private fun choose(context: Context, title: String, options: List<String>, heard: String, onChosen: (String) -> Unit) {
    AlertDialog.Builder(context).setTitle(title)
        .setItems((options + "Вписать: $heard").toTypedArray()) { _, which -> onChosen(options.getOrElse(which) { heard }) }
        .setNegativeButton("Отмена", null)
        .show()
}

private fun notUnderstood(context: Context, said: String) {
    AlertDialog.Builder(context).setMessage("Не понял: «$said». Поле не изменилось, попробуйте ещё раз.").setPositiveButton("Понятно", null).show()
}

private const val KM_DIGITS = 4
