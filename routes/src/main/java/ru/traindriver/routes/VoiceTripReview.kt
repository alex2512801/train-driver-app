package ru.traindriver.routes

import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.BrakePlace
import ru.traindriver.routes.route.BrakePlaceStore
import ru.traindriver.routes.route.Direction
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.RouteEntry
import ru.traindriver.routes.route.VoiceNumber
import ru.traindriver.routes.route.VoiceTrip

/** Что программа поняла из сказанного и куда это впишет. До "Записать" в поездке ничего не меняется:
 *  строку можно поправить, нажав на неё, или убрать. */
class VoiceTripReview(
    private val activity: AppCompatActivity, private val trip: RouteEntry, private val result: VoiceTrip.Result, private val said: String, private val save: (RouteEntry) -> Unit
) {
    private val lines = result.lines.toMutableList()
    private val density = activity.resources.displayMetrics.density
    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(12), 0)
    }

    private fun dp(value: Int) = (value * density).toInt()

    fun show() {
        if (lines.isEmpty()) {
            AlertDialog.Builder(activity).setTitle("Не поняла").setMessage("Услышано: «$said».\n\nСначала скажите, что это, потом значение: «явка восемь двадцать», «вес шесть тысяч триста».")
                .setPositiveButton("Понятно", null).show()
            return
        }
        fill()
        AlertDialog.Builder(activity).setTitle("Проверьте и запишите").setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton("Записать") { _, _ -> write() }.setNegativeButton("Отмена", null).setCancelable(false).show()
    }

    private fun fill() {
        content.removeAllViews()
        content.addView(text("Нажмите на строку, чтобы исправить, ✕ — чтобы не записывать.", R.color.text_dim, 14f))
        for (line in lines) content.addView(row(line))
        if (result.unknown.isNotEmpty()) content.addView(text("Не поняла: " + result.unknown.joinToString("; "), R.color.bad, 16f).apply { setPadding(0, dp(10), 0, 0) })
        content.addView(text("Услышано: $said", R.color.text_dim, 13f).apply { setPadding(0, dp(10), 0, 0) })
    }

    private fun text(value: CharSequence, color: Int, size: Float) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(activity.getColor(color))
    }

    private fun row(line: VoiceTrip.Line) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        val shown = SpannableStringBuilder("${line.title}: ")
        if (line.value.isEmpty()) shown.append("не ясно, выберите", ForegroundColorSpan(activity.getColor(R.color.bad)), 0)
        else shown.append(shown(line), StyleSpan(Typeface.BOLD), 0)
        if (line.old.isNotEmpty() && line.old != line.value) shown.append("  (было ${line.old})", ForegroundColorSpan(activity.getColor(R.color.warning)), 0)
        addView(text(shown, R.color.text_main, 18f).apply {
            minHeight = dp(44)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { correct(line) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(text("✕", R.color.text_dim, 20f).apply {
            minWidth = dp(44)
            minHeight = dp(44)
            gravity = Gravity.CENTER
            contentDescription = "Не записывать: ${line.title}"
            setOnClickListener {
                if (line.opens) lines.removeAll { it.group == line.group } else lines.remove(line)
                fill()
            }
        })
    }

    private fun shown(line: VoiceTrip.Line) = if (line.kind == VoiceTrip.Kind.PLACE) LineStations.label(line.value) else line.value

    private fun replace(line: VoiceTrip.Line, value: String) {
        lines[lines.indexOf(line)] = line.with(value)
        fill()
    }

    private fun correct(line: VoiceTrip.Line) {
        when {
            line.options.isNotEmpty() -> AlertDialog.Builder(activity).setTitle(line.title)
                .setItems((line.options + OTHER).toTypedArray()) { _, which -> line.options.getOrNull(which)?.let { replace(line, it) } ?: type(line) }
                .setNegativeButton("Отмена", null).show()
            line.kind == VoiceTrip.Kind.PLACE -> StationPicker.show(activity, line.title, allowEntrySignal = true) { replace(line, it) }
            else -> type(line)
        }
    }

    private fun type(line: VoiceTrip.Line) {
        if (line.kind == VoiceTrip.Kind.PLACE) return StationPicker.show(activity, line.title, allowEntrySignal = true) { replace(line, it) }
        val time = line.kind == VoiceTrip.Kind.TIME
        val field = EditText(activity).apply {
            inputType = if (line.kind == VoiceTrip.Kind.TEXT) InputType.TYPE_CLASS_TEXT else InputType.TYPE_CLASS_NUMBER
            hint = if (time) "четыре цифры: 0820" else ""
            setText(if (time) line.value.replace(":", "") else line.value)
            setSelection(text.length)
        }
        val frame = FrameLayout(activity).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(field)
        }
        val dialog = AlertDialog.Builder(activity).setTitle(line.title).setView(frame).setPositiveButton("Готово", null).setNegativeButton("Отмена", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = field.text.toString().trim()
            val value = if (time) VoiceNumber.typedTime(typed) else typed.ifEmpty { null }
            if (value == null) field.error = if (time) "Нужны четыре цифры, например 0820" else "Пусто" else {
                replace(line, value)
                dialog.dismiss()
            }
        }
    }

    private fun write() {
        val said = result.applyTo(trip, lines)
        val filled = if (said.fromStation == trip.fromStation && said.toStation == trip.toStation) said else
            BrakePlace.fill(BrakePlaceStore.load(activity), trip, said.copy(direction = if (said.isEven() == false) Direction.ODD else Direction.EVEN))
        save(filled)
        val unclear = lines.count { it.value.isEmpty() }
        Toast.makeText(activity, if (unclear == 0) "Записано" else "Записано, кроме неясного: $unclear", Toast.LENGTH_LONG).show()
        if (filled != trip && filled.branch.isBlank() && filled.needsBranchChoice()) chooseBranch(filled)
    }

    /** Километры после Карымской на востоке и на юге одинаковые. */
    private fun chooseBranch(filled: RouteEntry) {
        val branches = arrayOf(LineStations.BRANCH_EAST, LineStations.BRANCH_SOUTH)
        AlertDialog.Builder(activity).setTitle("На каком направлении?")
            .setItems(branches) { _, which -> save(BrakePlace.fill(BrakePlaceStore.load(activity), filled, filled.copy(branch = branches[which]))) }
            .setNegativeButton("Отмена", null).show()
    }

    companion object {
        private const val OTHER = "Другое…"
        const val HINT = "Можно всё подряд, одной фразой. Например:\n\n«Поезд две тысячи сто сорок один, электровоз три эс пять ка, номер тысяча семьсот сорок три, приписка Чита, вес шесть тысяч триста, " +
            "осей двести восемьдесят, условная семьдесят один».\n\n«Предупреждение шесть тысяч двести двадцать один шестьдесят, шесть тысяч двести тридцать пять сорок».\n\n" +
            "«Стоянка Карымская, прибытие десять двадцать, отправление десять сорок».\n\nКогда закончите, нажмите «Готово»."
    }
}
