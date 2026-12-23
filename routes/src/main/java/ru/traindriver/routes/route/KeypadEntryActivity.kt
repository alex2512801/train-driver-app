package ru.traindriver.routes.route

import android.os.Bundle
import android.view.View
import android.view.WindowManager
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


    private var allSpecs: List<InputSpec> = emptyList()
    private var activeIndex = 0

    private fun currentInputs(): List<InputSpec> = allSpecs.filter { it.isVisible() }

    /** Вызвать один раз из наследника после того, как все View полей и переключателей найдены. */
    protected fun bindKeypad(specs: List<InputSpec>) {
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        allSpecs = specs
        for (spec in allSpecs) {
            spec.view.setShowSoftInputOnFocus(false)
            spec.view.setOnClickListener { focusInput(spec.view) }
        }
        val digitButtonIds = listOf(
            R.id.keypadKey0, R.id.keypadKey1, R.id.keypadKey2, R.id.keypadKey3, R.id.keypadKey4,
            R.id.keypadKey5, R.id.keypadKey6, R.id.keypadKey7, R.id.keypadKey8, R.id.keypadKey9
        )
        digitButtonIds.forEachIndexed { digit, id ->
            findViewById<Button>(id).setOnClickListener { appendToActive(digit.toString()) }
        }
        findViewById<Button>(R.id.keypadUp).setOnClickListener { setActive(activeIndex - 1) }
        findViewById<Button>(R.id.keypadDown).setOnClickListener { setActive(activeIndex + 1) }
        findViewById<Button>(R.id.keypadBackspace).setOnClickListener {
            val input = currentInputs().getOrNull(activeIndex)?.view ?: return@setOnClickListener
            val (lo, hi) = selectionRange(input)
            if (hi > lo) {
                input.text.delete(lo, hi)
                input.setSelection(lo)
            } else if (lo > 0) {
                input.text.delete(lo - 1, lo)
                input.setSelection(lo - 1)
            }
        }
        findViewById<Button>(R.id.keypadClear).setOnClickListener {
            currentInputs().getOrNull(activeIndex)?.view?.text?.clear()
        }
        setActive(0)
    }

    /** Вызвать после того, как видимость/состав полей поменялись (переключатель и т.п.). */
    protected fun refreshKeypadTargets() {
        setActive(activeIndex)
    }

    private fun selectionRange(input: EditText): Pair<Int, Int> {
        val len = input.text.length
        val start = input.selectionStart.coerceIn(0, len)
        val end = input.selectionEnd.coerceIn(0, len)
        return minOf(start, end) to maxOf(start, end)
    }

    private fun focusInput(view: EditText) {
        val index = currentInputs().indexOfFirst { it.view === view }
        if (index >= 0) setActive(index, moveCursorToEnd = false)
    }

    private fun setActive(index: Int, moveCursorToEnd: Boolean = true) {
        val inputs = currentInputs()
        if (inputs.isEmpty()) return
        activeIndex = index.coerceIn(0, inputs.lastIndex)
        val input = inputs[activeIndex].view
        input.requestFocus()
        if (moveCursorToEnd) {
            input.post { input.setSelection(input.text.length) }
        }
        refreshFieldBackgrounds()
    }

    private fun refreshFieldBackgrounds() {
        val inputs = currentInputs()
        inputs.forEachIndexed { i, spec ->
            spec.view.setBackgroundColor(if (i == activeIndex) 0x405AAADC else 0x00000000)
        }
    }

    private fun appendToActive(digit: String) {
        val inputs = currentInputs()
        if (inputs.isEmpty()) return
        activeIndex = activeIndex.coerceIn(0, inputs.lastIndex)
        val spec = inputs[activeIndex]
        var (lo, hi) = selectionRange(spec.view)
        // Поле уже заполнено — новая цифра начинает его заново, а не удлиняет сверх нормы.
        if (spec.view.text.length - (hi - lo) + digit.length > spec.maxLength) {
            lo = 0
            hi = spec.view.text.length
        }
        val candidate = spec.view.text.toString().replaceRange(lo, hi, digit)
        if (spec.maxValue != null && (candidate.toIntOrNull() ?: 0) > spec.maxValue) return
        spec.view.text.replace(lo, hi, digit)
        spec.view.setSelection((lo + digit.length).coerceAtMost(spec.view.text.length))
        if (spec.view.text.length >= spec.maxLength && activeIndex < inputs.lastIndex) {
            setActive(activeIndex + 1)
        }
    }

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
}
