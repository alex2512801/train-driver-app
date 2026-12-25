package ru.traindriver.routes.route

import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.R

/**
 * Общая логика "общая цифровая клавиатура на все поля сразу" для экранов-вкладок "Нового
 * маршрута" (RoutePriemkaActivity/RouteEnergyActivity/RouteJourneyActivity/
 * RoutePassengerActivity).
 *
 * Подключение: разметка экрана должна содержать `<include layout="@layout/keypad_panel" />`.
 * Наследник в [onCreate] после своего `setContentView` и настройки полей вызывает
 * [bindKeypad], передав актуальный список полей — список может быть НЕ фиксированным (часть
 * полей появляется/пропадает по переключателям), поэтому [InputSpec.isVisible] — это функция,
 * а не статичный флаг, и наследник вызывает [refreshKeypadTargets] каждый раз, когда видимость
 * полей меняется.
 */
abstract class KeypadEntryActivity : AppCompatActivity() {

    /** [maxValue] — цифра, с которой число стало бы больше, не вводится (часы 23, минуты 59). */
    data class InputSpec(
        val view: EditText,
        val maxLength: Int,
        val maxValue: Int? = null,
        val isVisible: () -> Boolean = { true }
    )

    private var collectForm: ((RouteEntry) -> RouteEntry)? = null

    /** Как перенести поля экрана в черновик. Вызывается на каждом onPause — «Готово», «Назад»,
     *  сворачивание, звонок, — чтобы введённое не терялось. */
    protected fun autosave(collect: (RouteEntry) -> RouteEntry) {
        collectForm = collect
    }

    override fun onPause() {
        super.onPause()
        val collect = collectForm ?: return
        val draft = RouteDraftStore.draft ?: return
        RouteDraftStore.update(this, collect(draft))
    }

    /** Поля заполняются из черновика, а не из памяти Android: у одинаковых строк (документы, станции)
     *  одинаковые id, и он вписал бы во все строки значения последней. */
    override fun onRestoreInstanceState(savedInstanceState: Bundle) = Unit

    private var allSpecs: List<InputSpec> = emptyList()
    private var active: InputSpec? = null
    /** На поле только что перешли, и в нём уже что-то есть: первая цифра заменит это целиком. */
    private var startOver = false
    private val ownBackgrounds = java.util.IdentityHashMap<EditText, Drawable?>()

    private fun currentInputs(): List<InputSpec> = allSpecs.filter { it.isVisible() }

    /** Подключить поля экрана; вызывается и повторно, когда строк стало больше или меньше.
     *  Цифры всегда идут в то поле, на котором стоит фокус, — другого "текущего поля" нет. */
    protected fun bindKeypad(specs: List<InputSpec>) {
        if (ownBackgrounds.isEmpty()) bindButtons()
        val added = specs.filter { it.view !in ownBackgrounds }
        allSpecs = specs
        for (spec in added) {
            ownBackgrounds[spec.view] = spec.view.background
            spec.view.setShowSoftInputOnFocus(false)
            spec.view.isCursorVisible = false
            spec.view.setOnClickListener { activate(spec.view) }
        }
        val firstAdded = added.firstOrNull { it.isVisible() }
        if (firstAdded != null) moveTo(firstAdded) else refreshKeypadTargets()
    }

    private fun bindButtons() {
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, focused ->
            if (currentInputs().any { it.view === focused }) activate(focused as EditText) else deactivate()
        }
        val digitButtonIds = listOf(
            R.id.keypadKey0, R.id.keypadKey1, R.id.keypadKey2, R.id.keypadKey3, R.id.keypadKey4,
            R.id.keypadKey5, R.id.keypadKey6, R.id.keypadKey7, R.id.keypadKey8, R.id.keypadKey9
        )
        digitButtonIds.forEachIndexed { digit, id ->
            findViewById<Button>(id).setOnClickListener { appendDigit(digit.toString()) }
        }
        findViewById<Button>(R.id.keypadUp).setOnClickListener { moveBy(-1) }
        findViewById<Button>(R.id.keypadDown).setOnClickListener { moveBy(1) }
        findViewById<Button>(R.id.keypadBackspace).setOnClickListener { backspace() }
        findViewById<Button>(R.id.keypadClear).setOnClickListener { clearField() }
    }

    /** Вызвать после того, как видимость/состав полей поменялись (переключатель и т.п.). */
    protected fun refreshKeypadTargets() {
        if (currentInputs().none { it.view === active?.view }) deactivate()
    }

    private fun moveTo(spec: InputSpec) {
        spec.view.requestFocus()
        activate(spec.view)
    }

    private fun moveBy(step: Int) {
        val inputs = currentInputs()
        val index = inputs.indexOfFirst { it.view === active?.view }
        inputs.getOrNull(if (index < 0) 0 else index + step)?.let { moveTo(it) }
    }

    private fun activate(view: EditText) {
        if (active?.view === view) return
        val spec = currentInputs().find { it.view === view } ?: return
        deactivate()
        active = spec
        startOver = view.text.isNotEmpty()
        view.setBackgroundColor(ACTIVE_COLOR)
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun deactivate() {
        active?.view?.let { it.background = ownBackgrounds[it] }
        active = null
    }

    /** Поле с обычной клавиатурой (станция, фамилия), если фокус сейчас на нём. */
    private fun focusedTextField(): EditText? =
        (window.decorView.findFocus() as? EditText)?.takeIf { field -> allSpecs.none { it.view === field } }

    private fun appendDigit(digit: String) {
        val spec = active
        if (spec == null) {
            focusedTextField()?.let { it.text.replace(minOf(it.selectionStart, it.selectionEnd), maxOf(it.selectionStart, it.selectionEnd), digit) }
            return
        }
        val text = KeypadInput.append(spec.view.text.toString(), digit, spec.maxLength, spec.maxValue, startOver) ?: return
        startOver = false
        spec.view.setText(text)
        if (text.length < spec.maxLength) return
        val inputs = currentInputs()
        val next = inputs.getOrNull(inputs.indexOfFirst { it.view === spec.view } + 1) ?: return
        // В уже заполненную соседнюю строку сами не переходим, чтобы лишняя цифра её не затёрла.
        if (next.view === minuteOf(spec)?.view || next.view.text.isEmpty()) moveTo(next)
    }

    private fun backspace() {
        val spec = active
        if (spec == null) {
            focusedTextField()?.let { if (it.selectionEnd > 0) it.text.delete(it.selectionEnd - 1, it.selectionEnd) }
            return
        }
        val hour = hourOf(spec)
        if (spec.view.text.isEmpty() && hour != null) moveTo(hour)
        val target = active ?: return
        startOver = false
        target.view.setText(target.view.text.dropLast(1))
    }

    /** Очищает поле целиком; у времени — и часы, и минуты, и ввод начинается снова с часов. */
    private fun clearField() {
        val spec = active
        if (spec == null) {
            focusedTextField()?.text?.clear()
            return
        }
        val hour = hourOf(spec) ?: spec
        minuteOf(hour)?.view?.text?.clear()
        hour.view.text.clear()
        moveTo(hour)
        startOver = false
    }

    // Часы и минуты одного времени стоят в списке полей подряд.
    private fun minuteOf(spec: InputSpec): InputSpec? =
        if (spec.maxValue == MAX_HOUR) allSpecs.getOrNull(allSpecs.indexOfFirst { it.view === spec.view } + 1) else null

    private fun hourOf(spec: InputSpec): InputSpec? =
        if (spec.maxValue == MAX_MINUTE) allSpecs.getOrNull(allSpecs.indexOfFirst { it.view === spec.view } - 1) else null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemUi()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    private companion object {
        const val MAX_HOUR = 23
        const val MAX_MINUTE = 59
        const val ACTIVE_COLOR = 0xFF2B6A8F.toInt()
    }
}
