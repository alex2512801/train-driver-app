package ru.traindriver.routes

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.SuperscriptSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import ru.traindriver.routes.route.VoiceKind

/** Своя буквенная клавиатура: раскладка как у Samsung, сверху ряд цифр. "ё" и "ъ" — долгим
 *  нажатием на "е" и "ь". [onDigits] — вернуться к цифровой панели (null — кнопки "123" нет),
 *  [onEnter] — клавиша ввода в однострочном поле, [onVoice] — диктовка в поле [target] (null — кнопки нет). */
@SuppressLint("ViewConstructor")
class LetterKeyboard(context: Context, private val onDigits: (() -> Unit)?, private val onVoice: ((EditText) -> Unit)?, private val onEnter: () -> Unit) : LinearLayout(context) {

    /** Поле, в которое сейчас печатают. */
    var target: EditText? = null
        set(value) {
            if (field === value) return
            field = value
            capital = null
            locked = false
            symbols = false
            build()
        }

    /** Станции, подходящие к набранному: ряд подсказок над клавиатурой; null — подсказок нет. */
    var suggest: ((String) -> List<String>)? = null

    /** Заглавная, выбранная кнопкой ⇧; null — решает само поле (фамилия, начало предложения). */
    private var capital: Boolean? = null
    private var locked = false
    private var symbols = false
    private val letters = mutableListOf<Pair<TextView, String>>()
    private var shift: TextView? = null
    private val hints = LinearLayout(context)
    private val density = resources.displayMetrics.density
    private val erase = object : Runnable {
        override fun run() {
            backspace()
            postDelayed(this, ERASE_REPEAT_MS)
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.keyboard_back))
        setPadding(0, dp(3), 0, dp(3))
        build()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(erase)
    }

    /** Обновить буквы и подсказки: текст в поле поменялся. */
    fun refresh() {
        val big = isCapital()
        for ((view, letter) in letters) view.text = label(if (big) letter.uppercase() else letter, LONG[letter]?.let { if (big) it.uppercase() else it })
        shift?.apply {
            text = if (locked) "⇪" else "⇧"
            setTextColor(if (big) context.getColor(R.color.accent) else context.getColor(R.color.text_main))
        }
        showHints()
    }

    private fun isCapital(): Boolean {
        if (locked) return true
        capital?.let { return it }
        val field = target ?: return false
        return TextUtils.getCapsMode(field.text, field.selectionStart.coerceAtLeast(0), field.inputType and CAPS) != 0
    }

    private fun build() {
        removeAllViews()
        letters.clear()
        shift = null
        addView(hints, LayoutParams(LayoutParams.MATCH_PARENT, dp(HINT_DP)))
        row { DIGITS.forEach { sign(it.toString()) } }
        if (symbols) {
            for (line in SYMBOLS) row {
                line.forEach { sign(it.toString()) }
                if (line === SYMBOLS.last()) eraseKey()
            }
        } else {
            LETTERS.forEachIndexed { i, line ->
                row {
                    if (i == LETTERS.lastIndex) shift = key("⇧", special = true) { pressShift() }.apply { contentDescription = "Заглавные" }
                    line.forEach { letter(it.toString()) }
                    if (i == LETTERS.lastIndex) eraseKey()
                }
            }
        }
        row {
            if (onDigits != null) key("123", 1.4f, special = true) { onDigits.invoke() }
            key(if (symbols) "АБВ" else "!#№", 1.4f, special = true) {
                symbols = !symbols
                build()
            }
            sign(",")
            key("пробел", if (onVoice != null) 3.4f else 4.6f, size = 14f) { type(" ") }.tag = " "
            if (onVoice != null) key("🎤", 1.2f, special = true, size = 18f) { target?.let(onVoice) }.contentDescription = "Голос"
            sign(".")
            sign("-")
            key("⏎", 1.4f, special = true) { if (isMultiline()) type("\n") else onEnter() }.contentDescription = "Ввод"
        }
        refresh()
    }

    private fun isMultiline() = ((target?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

    private fun showHints() {
        val field = target
        val typed = field?.text?.toString()?.trim().orEmpty()
        val names = suggest?.invoke(typed).orEmpty().take(MAX_HINTS)
        hints.visibility = if (suggest == null) GONE else VISIBLE
        hints.removeAllViews()
        for (name in names) hints.addView(keyView(name, 1f, true, 14f) {
            field?.setText(name)
            field?.setSelection(field.text.length)
            refresh()
        })
    }

    private inline fun row(fill: LinearLayout.() -> Unit) {
        val row = LinearLayout(context)
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_DP)))
        row.fill()
    }

    private fun LinearLayout.key(text: String, weight: Float = 1f, special: Boolean = false, size: Float = if (text.length > 1) 14f else 21f, action: () -> Unit): TextView =
        keyView(text, weight, special, size, action).also { addView(it) }

    private fun LinearLayout.sign(text: String) = key(text) { type(text) }

    private fun LinearLayout.letter(letter: String) {
        val view = key(letter) { typeLetter(letter) }
        letters.add(view to letter)
        LONG[letter]?.let { other ->
            view.setOnLongClickListener {
                typeLetter(other)
                true
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun LinearLayout.eraseKey() {
        val view = key("⌫", special = true) { backspace() }
        view.contentDescription = "Стереть"
        view.setOnLongClickListener {
            erase.run()
            true
        }
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) removeCallbacks(erase)
            false
        }
    }

    private fun keyView(text: String, weight: Float, special: Boolean, size: Float, action: () -> Unit) = TextView(context).apply {
        this.text = text
        tag = text
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        textSize = size
        setTextColor(context.getColor(R.color.text_main))
        // Отступы внутри клавиши: в промежутке между буквами нажатие тоже срабатывает.
        val shape = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(if (special) context.getColor(R.color.key_special) else context.getColor(R.color.key))
        }
        background = InsetDrawable(RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_pressed)), shape, null), dp(2), dp(3), dp(2), dp(3))
        setPadding(0, 0, 0, 0)
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
        isFocusable = false
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            action()
        }
    }

    private fun label(letter: String, long: String?): CharSequence {
        if (long == null) return letter
        return SpannableString(letter + long).apply {
            val style = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            setSpan(RelativeSizeSpan(0.5f), letter.length, length, style)
            setSpan(SuperscriptSpan(), letter.length, length, style)
            setSpan(ForegroundColorSpan(context.getColor(R.color.key_hint)), letter.length, length, style)
        }
    }

    /** Один раз — одна заглавная, два раза подряд — все заглавные, ещё раз — выключить. */
    private fun pressShift() {
        when {
            locked -> {
                locked = false
                capital = false
            }
            capital == true -> locked = true
            else -> capital = !isCapital()
        }
        refresh()
    }

    private fun typeLetter(letter: String) = type(if (isCapital()) letter.uppercase() else letter)

    private fun type(text: String) {
        val field = target ?: return
        val from = minOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val to = maxOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        field.text.replace(from, to, text)
        capital = null
        refresh()
    }

    private fun backspace() {
        val field = target ?: return
        val from = minOf(field.selectionStart, field.selectionEnd)
        val to = maxOf(field.selectionStart, field.selectionEnd)
        if (from != to) field.text.delete(from, to) else if (from > 0) field.text.delete(from - 1, from)
        capital = null
        refresh()
    }

    private fun dp(value: Int) = (value * density).toInt()

    private companion object {
        const val DIGITS = "1234567890"
        val LETTERS = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        val LONG = mapOf("е" to "ё", "ь" to "ъ")
        val SYMBOLS = listOf("()/\"«»№%+=", "!?:;*'_&@#", "°±—…<>~")
        const val CAPS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        const val MAX_HINTS = 3
        const val ROW_DP = 50
        const val HINT_DP = 42
        const val ERASE_REPEAT_MS = 60L
    }
}

/** Показать окно со своей клавиатурой под [content]; телефонная в этом окне не появляется.
 *  Содержимое окна — [content], в нём стоит [field]. */
fun AlertDialog.showWithLetters(content: LinearLayout, field: EditText, kind: VoiceKind = field.voiceKind(), onEnter: () -> Unit) {
    val voice = context.findVoice()
    val keyboard = LetterKeyboard(context, onDigits = null, onVoice = voice?.let { { target -> it.fill(target, kind) } }, onEnter = onEnter)
    content.addView(keyboard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    window?.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
    show()
    window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
    field.requestFocus()
    keyboard.target = field
}
