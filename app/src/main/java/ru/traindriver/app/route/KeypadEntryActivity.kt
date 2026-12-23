package ru.traindriver.app.route

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.app.R

/**
 * Общая логика "общая цифровая клавиатура на все поля сразу" для экранов-вкладок "Нового
 * маршрута" (RoutePriemkaActivity/RouteEnergyActivity/RouteJourneyActivity/
 * RoutePassengerActivity) — та же логика курсора/активного поля, что раньше была прямо в
 * RouteEntryActivity (и в TrainParamsActivity/RestrictionsActivity), просто вынесена сюда,
 * чтобы не копировать её в каждый из четырёх экранов отдельно.
 *
 * Подключение: разметка экрана должна содержать `<include layout="@layout/keypad_panel" />`
 * (см. doc-комментарий там). Наследник в [onCreate] после своего `setContentView` и настройки
 * полей вызывает [bindKeypad], передав актуальный список полей — список может быть НЕ
 * фиксированным (часть полей появляется/пропадает по переключателям), поэтому [inputsProvider]
 * — это функция, а не статичный список, и наследник вызывает [refreshKeypadTargets] каждый
 * раз, когда видимость полей меняется.
 */
abstract class KeypadEntryActivity : AppCompatActivity() {

    data class InputSpec(val view: EditText, val maxLength: Int, val isVisible: () -> Boolean = { true })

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
            // post{} — см. TrainParamsActivity.setActive: requestFocus() не через касание
            // пальцем может позже сам выделить весь текст поля, затирая позицию курсора,
            // если её поставить раньше этого системного выделения.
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
        val (lo, hi) = selectionRange(spec.view)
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
