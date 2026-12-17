package ru.traindriver.app

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.app.route.ManualPositionStore

/**
 * "Ввод координаты" (кнопка в "Меню") — машинист: "нужно сделать пункт, тоже где-то в меню,
 * чтобы можно было вручную ввести координату и пикет. То есть, если нет GPS, вводишь координату
 * пикет, и он подтягивается на эту координату" — то же самое, что уже делает кнопка "Сигнал" в
 * нижней статусной строке (syncToNearestSignal), только к координате, введённой вручную, а не
 * к ближайшему сигналу. Сама установка позиции — в MainActivity.applyManualPosition(), эта
 * Activity только собирает км+пк и кладёт их в ManualPositionStore.pending.
 */
class ManualPositionActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // См. doc-комментарий в RestrictionsActivity.onCreate — та же подстраховка от системной
        // клавиатуры на уровне всего окна.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        setContentView(R.layout.activity_manual_position)
        hideSystemUi()

        val kmInput = findViewById<EditText>(R.id.mpKmInput)
        val pkInput = findViewById<EditText>(R.id.mpPkInput)
        val errorText = findViewById<TextView>(R.id.mpErrorText)

        val orderedInputs = listOf(kmInput, pkInput)
        val maxLengths = listOf(4, 2)
        for (input in orderedInputs) input.setShowSoftInputOnFocus(false)
        var activeIndex = 0

        fun refreshFieldBackgrounds() {
            orderedInputs.forEachIndexed { i, input ->
                input.setBackgroundColor(if (i == activeIndex) 0x405AAADC else 0x00000000)
            }
        }

        fun setActive(index: Int, moveCursorToEnd: Boolean = true) {
            activeIndex = index.coerceIn(0, orderedInputs.lastIndex)
            val input = orderedInputs[activeIndex]
            input.requestFocus()
            if (moveCursorToEnd) {
                // post{} — см. doc-комментарий у этого же приёма в TrainParamsActivity.setActive.
                input.post { input.setSelection(input.text.length) }
            }
            refreshFieldBackgrounds()
        }

        orderedInputs.forEachIndexed { index, input ->
            input.setOnClickListener { setActive(index, moveCursorToEnd = false) }
        }

        fun selectionRange(input: EditText): Pair<Int, Int> {
            val len = input.text.length
            val start = input.selectionStart.coerceIn(0, len)
            val end = input.selectionEnd.coerceIn(0, len)
            return minOf(start, end) to maxOf(start, end)
        }

        fun appendToActive(digit: String) {
            val input = orderedInputs[activeIndex]
            val (lo, hi) = selectionRange(input)
            input.text.replace(lo, hi, digit)
            input.setSelection((lo + digit.length).coerceAtMost(input.text.length))
            if (input.text.length >= maxLengths[activeIndex] && activeIndex < orderedInputs.lastIndex) {
                setActive(activeIndex + 1)
            }
        }

        val digitButtonIds = listOf(
            R.id.mpKey0, R.id.mpKey1, R.id.mpKey2, R.id.mpKey3, R.id.mpKey4,
            R.id.mpKey5, R.id.mpKey6, R.id.mpKey7, R.id.mpKey8, R.id.mpKey9
        )
        digitButtonIds.forEachIndexed { digit, id ->
            findViewById<Button>(id).setOnClickListener { appendToActive(digit.toString()) }
        }
        findViewById<Button>(R.id.mpKeyUp).setOnClickListener { setActive(activeIndex - 1) }
        findViewById<Button>(R.id.mpKeyDown).setOnClickListener { setActive(activeIndex + 1) }
        findViewById<Button>(R.id.mpBackspaceButton).setOnClickListener {
            val input = orderedInputs[activeIndex]
            val (lo, hi) = selectionRange(input)
            if (hi > lo) {
                input.text.delete(lo, hi)
                input.setSelection(lo)
            } else if (lo > 0) {
                input.text.delete(lo - 1, lo)
                input.setSelection(lo - 1)
            }
        }
        findViewById<Button>(R.id.mpClearButton).setOnClickListener {
            orderedInputs[activeIndex].text.clear()
        }
        setActive(0)

        findViewById<Button>(R.id.mpApplyButton).setOnClickListener {
            val km = kmInput.text.toString().toIntOrNull()
            val pk = pkInput.text.toString().toIntOrNull()
            if (km == null || pk == null || pk < 1 || pk > 10) {
                errorText.visibility = View.VISIBLE
                return@setOnClickListener
            }
            ManualPositionStore.pending = ManualPositionStore.Request(km, pk)
            finish()
        }

        findViewById<Button>(R.id.mpCloseButton).setOnClickListener { finish() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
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
