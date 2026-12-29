package ru.traindriver.routes.route

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.LetterKeyboard
import ru.traindriver.routes.R
import ru.traindriver.routes.VoiceHost
import ru.traindriver.routes.VoiceInput
import ru.traindriver.routes.fill
import ru.traindriver.routes.voiceKind

/**
 * Клавиатуры только свои: у числовых полей — цифровая панель, у текстовых — [LetterKeyboard], между
 * ними "АБВ" и "123". Телефонная не появляется никогда. Панель видна, только пока заполняют поле,
 * и убирается длинной клавишей внизу экрана; сама клавиша остаётся и открывает её снова.
 *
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
abstract class KeypadEntryActivity : AppCompatActivity(), VoiceHost {

    /** [decimal] — в числе бывает запятая. [maxValue] — цифра, с которой число стало бы больше, не вводится (часы 23, минуты 59). */
    data class InputSpec(
        val view: EditText,
        val maxLength: Int,
        val maxValue: Int? = null,
        val decimal: Boolean = false,
        /** Часы промежутка времени, их бывает и больше 24; следом в списке идут минуты. */
        val duration: Boolean = false,
        /** Номер бывает двойным, через черту: "1614/1743". [maxLength] — длина одного номера. */
        val pair: Boolean = false,
        /** Одна скорость или две через черту, черта ставится сама, см. [KeypadInput.range]. */
        val range: Boolean = false,
        val isVisible: () -> Boolean = { true }
    )

    override val voice = VoiceInput(this)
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
    private val digitsFirst = mutableSetOf<View>()
    private val stationFields = mutableSetOf<View>()
    private val numberFields = mutableSetOf<View>()
    private val chainFields = mutableSetOf<View>()
    /** Чем набирали в последнем из [chainFields]: следующее откроется с той же клавиатурой. */
    private var chainLetters = false
    private var lettersOn = false
    private var panelClosed = false
    private var closeable = false
    private val letters by lazy { LetterKeyboard(this, onDigits = ::showDigits, onVoice = ::dictateText, onEnter = ::enter) }
    private val closeLetters = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closePanel()
    }
    private val panelKey by lazy { layoutInflater.inflate(R.layout.keypad_toggle, null) as Button }
    /** Поле, которое заполняли последним: к нему клавиатура и вернётся. */
    private var lastField: EditText? = null
    private val ownBackgrounds = java.util.IdentityHashMap<EditText, Drawable?>()

    private fun currentInputs(): List<InputSpec> = allSpecs.filter { it.isVisible() }

    /** Подключить поля экрана; вызывается и повторно, когда строк стало больше или меньше.
     *  [open] = false — экран в основном читают: клавиатура появится по нажатию на поле, «Назад» её уберёт.
     *  Цифры всегда идут в то поле, на котором стоит фокус, — другого "текущего поля" нет. */
    protected fun bindKeypad(specs: List<InputSpec>, open: Boolean = true) {
        closeable = !open
        if (letters.parent == null) bindButtons()
        val added = specs.filter { it.view !in ownBackgrounds }
        allSpecs = specs
        for (spec in added) {
            ownBackgrounds[spec.view] = spec.view.background
            spec.view.isCursorVisible = false
            spec.view.setOnClickListener {
                activate(spec.view)
                panelClosed = false
                showPanel()
            }
        }
        val firstAdded = added.firstOrNull { it.isVisible() }
        if (!open) panelClosed = true
        if (open && firstAdded != null) moveTo(firstAdded) else refreshKeypadTargets()
        showPanel()
    }

    /** Поле, где чаще набирают цифры, но бывают и буквы (километр или станция, путь): открывается
     *  цифровая панель, буквы — по "АБВ". Остальные текстовые поля сразу открывают буквы.
     *  [stations] — предлагать над буквами подходящие станции, [numbers] — голосом сюда диктуют число. */
    protected fun useKeypadFor(field: EditText, stations: Boolean = false, numbers: Boolean = false) {
        if (numbers) numberFields.add(field)
        digitsFirst.add(field)
        if (stations) stationFields.add(field)
    }

    /** Поле из ряда, который заполняют подряд, см. [fieldNextTo]: клавиатура в нём та же, что была в прошлом таком поле. */
    protected fun chain(field: EditText) {
        chainFields.add(field)
    }

    /** Для экрана, где поля с буквами и цифрами идут вперемешку: куда перейти от [field] вперёд
     *  ([step] = 1) или назад (-1); null — некуда. */
    protected open fun fieldNextTo(field: EditText, step: Int): EditText? {
        val inputs = currentInputs()
        return inputs.getOrNull(inputs.indexOfFirst { it.view === field } + step)?.view
    }

    protected fun goTo(field: EditText) {
        currentInputs().find { it.view === field }?.let { return moveTo(it) }
        field.requestFocus()
        field.setSelection(field.text.length)
        // Пока экран только создаётся, о переходе на поле система не сообщает.
        onFocus(field)
    }

    /** Поле заполнено: дальше, если следующее ещё пустое. */
    protected fun goOn(field: EditText) {
        fieldNextTo(field, 1)?.takeIf { it.text.isEmpty() }?.let { goTo(it) }
    }

    private fun enter() {
        val next = focusedTextField()?.takeIf { it in chainFields }?.let { fieldNextTo(it, 1) }
        if (next != null) goTo(next) else closePanel()
    }

    /** Вернуть цифровую панель, если открыты буквы. */
    protected fun showDigits() = showLetters(false)

    protected fun showLettersFor(field: EditText) {
        field.requestFocus()
        showLetters(true)
    }

    private fun showLetters(show: Boolean) {
        lettersOn = show
        if (focusedTextField()?.let { it in chainFields } == true) chainLetters = show
        panelClosed = false
        showPanel()
    }

    /** Какая из двух панелей видна: цифры, буквы или никакой. */
    private fun showPanel() {
        val textField = if (active == null) focusedTextField() else null
        val field = if (panelClosed) null else active?.view ?: textField
        val showLetters = field != null && textField != null && lettersOn
        findViewById<Button>(R.id.keypadComma).apply {
            text = if (active?.pair == true) "/" else ","
            visibility = if (active?.decimal == true || active?.pair == true) View.VISIBLE else View.GONE
        }
        findViewById<View>(R.id.keypadLetters).visibility = if (textField != null) View.VISIBLE else View.GONE
        val digits = findViewById<View>(R.id.keypadPanel)
        val wasShown = digits.visibility == View.VISIBLE || letters.visibility == View.VISIBLE
        digits.visibility = if (field == null || showLetters) View.GONE else View.VISIBLE
        letters.visibility = if (showLetters) View.VISIBLE else View.GONE
        if (field != null) lastField = field
        panelKey.text = if (field != null) "▼  Скрыть клавиатуру" else "▲  Показать клавиатуру"
        // Пока клавиатуру ни разу не открывали или заполнять нечего, клавиша ни к чему.
        panelKey.visibility = if (lastField != null && (field ?: fieldToFill()) != null) View.VISIBLE else View.GONE
        closeLetters.isEnabled = showLetters || (closeable && field != null)
        if (textField != null) {
            letters.suggest = if (textField in stationFields) LineStations::search else null
            letters.target = textField
            letters.refresh()
            // Повторное нажатие на поле снова открывает закрытую клавиатуру.
            textField.setOnClickListener {
                panelClosed = false
                showPanel()
            }
        }
        // Панель появилась и могла закрыть само поле.
        if (field != null && (!wasShown || showLetters)) digits.post { field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height)) }
    }

    private fun closePanel() {
        panelClosed = true
        showPanel()
    }

    private fun togglePanel() {
        if (findViewById<View>(R.id.keypadPanel).visibility == View.VISIBLE || letters.visibility == View.VISIBLE) return closePanel()
        panelClosed = false
        if (active == null && focusedTextField() == null) fieldToFill()?.let { field ->
            currentInputs().find { it.view === field }?.let { moveTo(it) } ?: field.requestFocus()
        }
        showPanel()
    }

    private fun fieldToFill(): EditText? =
        lastField?.takeIf { it.isShown } ?: firstField(findViewById(android.R.id.content))

    private fun firstField(view: View): EditText? = when {
        view.visibility != View.VISIBLE -> null
        view is EditText -> view.takeIf { it.isEnabled && it.isFocusable }
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { firstField(view.getChildAt(it)) }
        else -> null
    }

    /** Клавиша стоит в нижнем ряду рядом с "ГОТОВО", чтобы не отнимать место; где там несколько кнопок — своей строкой. */
    private fun addPanelKey(parent: ViewGroup) {
        val row = parent.getChildAt(parent.childCount - 1) as LinearLayout
        val margin = (6 * resources.displayMetrics.density).toInt()
        val alone = row.childCount > 1
        val size = if (alone) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        size.setMargins(margin, margin, margin, margin)
        if (alone) parent.addView(panelKey, parent.childCount - 1, size) else row.addView(panelKey, 0, size)
        panelKey.setOnClickListener { togglePanel() }
    }

    private fun bindButtons() {
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        val digits = findViewById<View>(R.id.keypadPanel)
        (digits.parent as ViewGroup).let { it.addView(letters, it.indexOfChild(digits) + 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        addPanelKey(digits.parent as ViewGroup)
        onBackPressedDispatcher.addCallback(this, closeLetters)
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, focused ->
            onFocus(focused)
        }
        val digitButtonIds = listOf(
            R.id.keypadKey0, R.id.keypadKey1, R.id.keypadKey2, R.id.keypadKey3, R.id.keypadKey4,
            R.id.keypadKey5, R.id.keypadKey6, R.id.keypadKey7, R.id.keypadKey8, R.id.keypadKey9
        )
        digitButtonIds.forEachIndexed { digit, id ->
            findViewById<Button>(id).setOnClickListener { appendDigit(digit.toString()) }
        }
        findViewById<Button>(R.id.keypadComma).setOnClickListener { appendComma() }
        findViewById<Button>(R.id.keypadLetters).setOnClickListener { showLetters(true) }
        findViewById<Button>(R.id.keypadVoice).setOnClickListener { dictate() }
        findViewById<Button>(R.id.keypadUp).setOnClickListener { moveBy(-1) }
        findViewById<Button>(R.id.keypadDown).setOnClickListener { moveBy(1) }
        findViewById<Button>(R.id.keypadBackspace).setOnClickListener { backspace() }
        findViewById<Button>(R.id.keypadClear).setOnClickListener { clearField() }
    }

    private fun onFocus(focused: View?) {
        if (focused != null && currentInputs().any { it.view === focused }) activate(focused as EditText) else deactivate()
        panelClosed = false
        lettersOn = if (focused in chainFields) chainLetters else focused !in digitsFirst
        showPanel()
    }

    /** Вызвать после того, как видимость/состав полей поменялись (переключатель и т.п.). */
    protected fun refreshKeypadTargets() {
        if (currentInputs().none { it.view === active?.view }) deactivate()
        showPanel()
    }

    private fun moveTo(spec: InputSpec) {
        spec.view.requestFocus()
        activate(spec.view)
    }

    private fun moveBy(step: Int) {
        val from = active?.view ?: focusedTextField()?.takeIf { it in chainFields || fieldNextTo(it, step) != null }
        if (from != null) fieldNextTo(from, step)?.let { goTo(it) } else currentInputs().firstOrNull()?.let { moveTo(it) }
    }

    private fun activate(view: EditText) {
        if (active?.view === view) return
        val spec = currentInputs().find { it.view === view } ?: return
        deactivate()
        active = spec
        startOver = view.text.isNotEmpty()
        view.setBackgroundColor(getColor(R.color.field_active))
        showPanel()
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
        val old = spec.view.text.toString()
        if (spec.range) {
            val digits = KeypadInput.append(old.replace("/", ""), digit, spec.maxLength, null, startOver) ?: return
            startOver = false
            spec.view.setText(KeypadInput.range(digits))
            if (digits.length >= spec.maxLength) moveOn(spec)
            return
        }
        val before = if (spec.pair && !startOver) KeypadInput.beforeSlash(old) else ""
        val text = KeypadInput.append(old.drop(before.length), digit, spec.maxLength, spec.maxValue, startOver) ?: return
        startOver = false
        spec.view.setText(before + text)
        if (text.length >= spec.maxLength) moveOn(spec)
    }

    private fun moveOn(spec: InputSpec) {
        // В уже заполненную соседнюю строку сами не переходим, чтобы лишняя цифра её не затёрла.
        minuteOf(spec)?.let { moveTo(it) } ?: goOn(spec.view)
    }

    /** Сколько цифр ждать в этом поле, если это понятно по соседним: тогда диктовка закончится сама. */
    protected open fun expectedLength(field: EditText): Int? = null

    private fun dictate() {
        val spec = active ?: return focusedTextField()?.let { dictateText(it) } ?: Unit
        val field = spec.view
        val hour = if (minuteOf(spec) != null) spec else hourOf(spec)
        if (hour?.duration == true) {
            voice.listen("Скажите, сколько часов", "Например: тридцать шесть часов двадцать минут", words = VoiceNumber.WORDS + VoiceNumber.HOUR_WORDS, show = {
                VoiceNumber.duration(it)?.let { (h, m) -> "$h:$m" } ?: it
            }) { said ->
                val (hours, minutes) = VoiceNumber.duration(said) ?: return@listen notUnderstood(said)
                hour.view.setText(hours)
                minuteOf(hour)?.view?.setText(minutes)
            }
            return
        }
        if (hour != null) {
            voice.listen(
                "Скажите время", "Например: двенадцать сорок", words = VoiceNumber.WORDS,
                isComplete = { VoiceNumber.time(it)?.second != null },
                show = { said -> VoiceNumber.time(said)?.let { "${it.first}:${it.second ?: ""}" } ?: said }
            ) { said ->
                val time = VoiceNumber.time(said)
                val minute = minuteOf(hour)
                if (time == null || minute == null) return@listen notUnderstood(said)
                hour.view.setText(time.first)
                minute.view.setText(time.second ?: "")
                if (time.second == null) moveTo(minute) else moveTo(minute).also { moveOn(minute) }
            }
            return
        }
        val length = expectedLength(field) ?: spec.maxLength
        fun digits(said: String) = VoiceNumber.digits(said, spec.decimal)
        voice.listen(
            "Скажите число", "Можно по одной цифре: «девять, ноль, два…», можно целиком", words = VoiceNumber.WORDS,
            isComplete = { !spec.decimal && digits(it).length >= length }, show = ::digits
        ) { said ->
            val digits = digits(said)
            when {
                digits.isEmpty() -> notUnderstood(said)
                digits.length > spec.maxLength -> notUnderstood(digits, "Слишком много цифр")
                else -> {
                    val old = field.text.toString()
                    field.setText(if (spec.range) KeypadInput.range(digits) else if (spec.pair && old.endsWith("/")) old + digits else digits)
                    startOver = false
                    moveOn(spec)
                }
            }
        }
    }

    /** В поле, где бывают и буквы, и цифры, диктуют одинаково с обеих клавиатур. */
    private fun dictateText(field: EditText) {
        val kind = when (field) {
            in stationFields -> VoiceKind.STATION
            in numberFields -> VoiceKind.NUMBER
            else -> field.voiceKind()
        }
        voice.fill(field, kind)
    }

    private fun notUnderstood(said: String, what: String = "Не понял") {
        AlertDialog.Builder(this).setMessage("$what: «$said». Поле не изменилось, попробуйте ещё раз.").setPositiveButton("Понятно", null).show()
    }

    override fun onStop() {
        super.onStop()
        voice.stop()
    }

    private fun appendComma() {
        val spec = active ?: return
        val field = spec.view
        if (spec.pair) {
            startOver = false
            field.setText(KeypadInput.slash(field.text.toString()))
            return
        }
        val text = if (startOver) "" else field.text.toString()
        startOver = false
        if (',' !in text) field.setText(text.ifEmpty { "0" } + ",")
    }

    private fun backspace() {
        val spec = active
        if (spec == null) {
            focusedTextField()?.let { if (it.selectionEnd > 0) it.text.delete(it.selectionEnd - 1, it.selectionEnd) }
            return
        }
        val hour = hourOf(spec)
        if (spec.view.text.isEmpty() && hour != null) moveTo(hour)
        val before = if (spec.view.text.isEmpty()) fieldNextTo(spec.view, -1)?.takeIf { it in chainFields } else null
        if (before != null) {
            goTo(before)
            before.text.delete((before.text.length - 1).coerceAtLeast(0), before.text.length)
            return
        }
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
        if (spec.maxValue == MAX_HOUR || spec.duration) allSpecs.getOrNull(allSpecs.indexOfFirst { it.view === spec.view } + 1) else null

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
    }
}
