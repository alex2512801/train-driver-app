package ru.traindriver.routes

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import ru.traindriver.routes.route.BrakePlace
import ru.traindriver.routes.route.BrakePlaceStore
import ru.traindriver.routes.route.EmmReport
import ru.traindriver.routes.route.EnergyNorm
import ru.traindriver.routes.route.EnergyNormTable
import ru.traindriver.routes.route.EnergySection
import ru.traindriver.routes.route.LineStations
import ru.traindriver.routes.route.MonthSplit
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.NormSheet
import ru.traindriver.routes.route.NormStore
import ru.traindriver.routes.route.XlsxTemplate
import java.io.File
import java.util.zip.ZipException
import kotlin.concurrent.thread

/** "База данных": места проб тормозов и нормы электроэнергии. Когда они меняются, машинист загружает новую таблицу Excel и
 *  указывает месяц, с которого она действует; прежние поездки считаются по прежним нормам. */
class DatabaseActivity : AppCompatActivity() {
    private val container by lazy { findViewById<LinearLayout>(R.id.dbContainer) }

    private var showBrakes = true
    /** Какие пробы показаны, см. [LISTS]. */
    private var list = 0

    /** Какую норму показать: месяц ("" — нормы программы), серия и участок. */
    private var month = ""
    private var series = EnergyNormTable.SERIES.first()
    private var section = 1

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) read(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_database)
        findViewById<Button>(R.id.dbDoneButton).setOnClickListener { finish() }
        month = savedInstanceState?.getString(MONTH) ?: NormStore.all(this).lastOrNull()?.month ?: ""
        series = savedInstanceState?.getString(SERIES) ?: series
        section = savedInstanceState?.getInt(SECTION) ?: section
        showBrakes = savedInstanceState?.getBoolean(BRAKES) ?: showBrakes
        list = savedInstanceState?.getInt(LIST) ?: list
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(MONTH, month)
        outState.putString(SERIES, series)
        outState.putInt(SECTION, section)
        outState.putBoolean(BRAKES, showBrakes)
        outState.putInt(LIST, list)
    }

    private fun show() {
        container.removeAllViews()
        container.addView(LinearLayout(this).apply {
            for ((name, brakes) in listOf("Пробы тормозов" to true, "Нормы эл. энергии" to false)) addView(button(name, if (brakes) "brakes" else "norms") {
                showBrakes = brakes
                show()
            }.apply { if (brakes == showBrakes) setTextColor(getColor(R.color.accent)) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (brakes) marginEnd = dp(8) })
        })
        if (showBrakes) showBrakePlaces() else showNorms()
    }

    private fun showNorms() {
        val saved = NormStore.all(this)
        container.addTitle("НОРМЫ ЭЛЕКТРОЭНЕРГИИ")
        container.addView(label("Поездка считается по нормам, которые действовали в её месяце.", R.color.text_label, 14f), margins(bottom = 6))
        val cards = listOf(EmmReport.Card("Первые нормы", listOf(EmmReport.Line("Откуда", "из вашего маршрутного листа 2026 года")))) +
            saved.map { EmmReport.Card("С ${from(it.month)}", listOf(EmmReport.Line("Откуда", it.source))) }
        cards.forEachIndexed { i, card ->
            container.addView(container.cardView(card, valueWeight = 3f).apply {
                saved.getOrNull(i - 1)?.let { own -> setOnClickListener { askDelete(own) } }
            }, margins(bottom = 6))
        }
        if (saved.isNotEmpty()) container.addView(label("Чтобы убрать загруженные нормы, нажмите на них.", R.color.text_label, 13f), margins(bottom = 6))
        container.addView(button("Загрузить новые нормы из Excel", "load") { explain() }, margins(top = 4))

        container.addTitle("ПОСМОТРЕТЬ НОРМУ")
        if (saved.none { it.month == month }) month = ""
        if (saved.isNotEmpty()) container.addView(button(title(month), "month") {
            val months = listOf("") + saved.map { it.month }
            choose("Какие нормы", months.map { title(it) }) { month = months[it] }
        }, margins(bottom = 6))
        val table = table(month)
        container.addView(button(series, "series") { choose("Серия", EnergyNormTable.SERIES) { series = EnergyNormTable.SERIES[it] } }, margins(bottom = 6))
        container.addView(button(EnergySection.NAMES[section - 1], "section") { choose("Участок", EnergySection.NAMES) { section = it + 1 } }, margins(bottom = 6))
        container.addView(row("т на ось", "с РТ", "без РТ", R.color.text_label))
        for (load in table.loads(series)) {
            val (with, without) = listOf(true, false).map { regen -> table.coefficient(series, load, section, regen)?.let { EnergyNorm.number(it) } ?: "—" }
            container.addView(row("$load", with, without, R.color.text_main))
        }
    }

    /** Первую по ходу пробу программа вписывает в поездку сама, см. [BrakePlace.fill]. */
    private fun showBrakePlaces() {
        val places = BrakePlaceStore.load(this)
        container.addView(label("Когда в поездке указаны «Откуда» и «Куда», первая проба по ходу впишется сама. Чтобы исправить или удалить место, нажмите на него.", R.color.text_label, 14f), margins(top = 10, bottom = 6))
        container.addView(button("${LISTS[list]}  ▾", "list") { choose("Какие пробы", LISTS) { list = it } }, margins(bottom = 6))
        container.addView(button("+ Место пробы", "brake") { editBrakePlace(null) }, margins(bottom = 10))
        for (place in BrakePlace.sorted(places, even = list % 2 == 0).filter { it.isSouth == list > 1 }) {
            container.addView(container.cardView(EmmReport.Card(place.title, listOf(EmmReport.Line(place.point, "${place.speeds} км/ч"))), valueWeight = 1.3f).apply {
                setOnClickListener { editBrakePlace(place) }
            }, margins(bottom = 4))
        }
    }

    private fun editBrakePlace(old: BrakePlace?) {
        val view = layoutInflater.inflate(R.layout.dialog_brake_place, null)
        fun field(id: Int, value: String?) = view.findViewById<EditText>(id).apply { setText(value.orEmpty()) }
        val km = field(R.id.bpKm, old?.km)
        val pk = field(R.id.bpPk, old?.pk)
        val speed = field(R.id.bpSpeed, old?.speed ?: "60")
        val name = field(R.id.bpSection, old?.section)
        val doubled = view.findViewById<CheckBox>(R.id.bpDoubled).apply { isChecked = old?.doubled == true }
        val direction = view.findViewById<RadioGroup>(R.id.bpDirection)
        direction.check(if (old?.even ?: (list % 2 == 0)) R.id.bpEven else R.id.bpOdd)
        val branch = view.findViewById<RadioGroup>(R.id.bpBranch)
        old?.branch?.ifEmpty { null }?.let { branch.check(if (it == LineStations.BRANCH_EAST) R.id.bpEast else R.id.bpSouth) }
        fun showBranch() { branch.visibility = if (BrakePlace.needsBranch(km.text.toString())) View.VISIBLE else View.GONE }
        showBranch()
        km.doAfterTextChanged { showBranch() }
        fun save(places: List<BrakePlace>) {
            BrakePlaceStore.save(this, places)
            show()
        }
        val builder = AlertDialog.Builder(this).setTitle(if (old == null) "Новое место пробы" else "Место пробы").setView(view)
            .setPositiveButton("Записать", null).setNegativeButton("Отмена", null)
        if (old != null) builder.setNeutralButton("Удалить") { _, _ -> save(BrakePlaceStore.load(this) - old) }
        val dialog = builder.create()
        dialog.show()
        // Пока не всё заполнено, окно не закрывается.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val error = when {
                km.text.length != 4 -> "Впишите километр, четыре цифры"
                pk.text.isEmpty() -> "Впишите пикет"
                branch.visibility == View.VISIBLE && branch.checkedRadioButtonId == View.NO_ID -> "Выберите: восток или юг"
                else -> null
            }
            if (error != null) {
                view.findViewById<TextView>(R.id.bpError).apply {
                    text = error
                    visibility = View.VISIBLE
                }
                return@setOnClickListener
            }
            val side = if (branch.visibility != View.VISIBLE) "" else if (branch.checkedRadioButtonId == R.id.bpEast) LineStations.BRANCH_EAST else LineStations.BRANCH_SOUTH
            val place = BrakePlace(direction.checkedRadioButtonId == R.id.bpEven, km.text.toString(), pk.text.toString(), speed.text.toString(), side,
                name.text.toString().trim(), old?.table?.takeIf { speed.text.toString() == old.speed }.orEmpty(), doubled.isChecked)
            // Показать тот список, где это место теперь лежит.
            list = (if (place.even) 0 else 1) + if (place.isSouth) 2 else 0
            save(BrakePlaceStore.load(this) - listOfNotNull(old).toSet() + place)
            dialog.dismiss()
        }
    }

    private fun table(month: String): EnergyNormTable = EnergyNormTable.load(this).let { if (month.isEmpty()) it else it.on(month) }

    private fun title(month: String) = if (month.isEmpty()) "Первые нормы" else "Нормы с ${from(month)}"

    private fun from(month: String) = "1.${month.takeLast(2)}.${month.take(4)}"

    private fun row(one: String, two: String, three: String, color: Int) = LinearLayout(this).apply {
        setPadding(dp(10), dp(3), dp(10), dp(3))
        for (text in listOf(one, two, three)) addView(label(text, color, 16f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun button(title: String, key: String, action: () -> Unit) = Button(ContextThemeWrapper(this, R.style.HeaderToggleButton), null, 0, R.style.HeaderToggleButton).apply {
        text = title
        tag = key
        setOnClickListener { action() }
    }

    private fun choose(title: String, names: List<String>, chosen: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(names.toTypedArray()) { _, which ->
            chosen(which)
            show()
        }.setNegativeButton("Отмена", null).show()
    }

    private fun askDelete(saved: NormStore.Saved) {
        AlertDialog.Builder(this).setMessage("Убрать нормы с ${from(saved.month)}? Поездки с этого месяца посчитаются по прежним нормам.")
            .setPositiveButton("Убрать") { _, _ ->
                NormStore.delete(this, saved.month)
                show()
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun explain() {
        AlertDialog.Builder(this).setTitle("Новые нормы")
            .setMessage("Нужен файл Excel (.xlsx) с листом «${NormSheet.NAME}» — таким же, как в вашем маршрутном листе. Проще всего взять свой маршрутный лист и вписать новые цифры на этот лист, не меняя порядок участков.\n\nСначала программа покажет, что изменилось, и спросит, с какого месяца считать.")
            .setPositiveButton("Выбрать файл") { _, _ -> pick.launch(arrayOf(XLSX, "application/octet-stream")) }
            .setNegativeButton("Отмена", null).show()
    }

    private fun read(uri: Uri) {
        val progress = AlertDialog.Builder(this).setMessage("Читаю таблицу…").setCancelable(false).show()
        thread {
            val result = runCatching {
                val file = File(cacheDir, "norms.xlsx")
                try {
                    requireNotNull(contentResolver.openInputStream(uri)) { "файл не открывается" }.use { input -> file.outputStream().use { input.copyTo(it) } }
                    NormSheet.read(XlsxTemplate(file))
                } finally {
                    file.delete()
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                result.onSuccess { chooseMonth(it, nameOf(uri)) }.onFailure {
                    message(when (it) {
                        is NormSheet.Wrong -> it.message!!
                        is ZipException, is IllegalArgumentException -> "Это не таблица Excel (.xlsx). Если файл старого вида (.xls), пересохраните его в Excel как .xlsx."
                        else -> "Не получилось: ${it.message ?: it}"
                    } + "\n\nНормы в программе не изменились.")
                }
            }
        }
    }

    private fun chooseMonth(new: EnergyNormTable, source: String) {
        val now = MoscowTime.format("yyyy-MM").format(System.currentTimeMillis()).split("-").map { it.toInt() }
        val months = (-12..6).map { now[0] * 12 + now[1] - 1 + it }.map { "%04d-%02d".format(it / 12, it % 12 + 1) }.reversed()
        AlertDialog.Builder(this).setTitle("С какого месяца действуют?")
            .setItems(months.map { "${MonthSplit.title(it)} ${it.take(4)}" }.toTypedArray()) { _, which -> confirm(new, months[which], source) }
            .setNegativeButton("Отмена", null).show()
    }

    private fun confirm(new: EnergyNormTable, month: String, source: String) {
        val old = table(month)
        val differences = new.orElse(old).differences(old)
        if (differences.isEmpty()) {
            message("В этом файле нормы такие же, как в программе на этот месяц. Менять нечего.")
            return
        }
        val examples = differences.distinctBy { it.series }.joinToString("\n\n") { d ->
            fun norm(value: Double?) = value?.let { EnergyNorm.number(it) } ?: "нет"
            "${d.series}: изменилось цифр ${differences.count { it.series == d.series }}. Например, ${EnergySection.NAMES[d.section - 1]}, ${d.load} т на ось, ${if (d.withRegen) "с РТ" else "без РТ"}: было ${norm(d.old)}, стало ${norm(d.new)}."
        }
        val absent = EnergyNormTable.SERIES - new.series
        val later = NormStore.all(this).filter { it.month > month }
        val text = listOfNotNull(
            examples,
            if (absent.isEmpty()) null else "В файле нет таблиц: ${absent.joinToString(", ")}. Для них останутся прежние нормы.",
            if (later.isEmpty()) null else "С ${from(later.first().month)} действуют другие, уже загруженные нормы.",
            "Поездки до этого месяца не пересчитаются."
        ).joinToString("\n\n")
        AlertDialog.Builder(this).setTitle("Нормы с ${from(month)}").setMessage(text)
            .setPositiveButton("Записать") { _, _ ->
                NormStore.save(this, month, "$source, загружено ${MoscowTime.format("dd.MM.yyyy").format(System.currentTimeMillis())}", new.orElse(old))
                this.month = month
                show()
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun nameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "файл"

    private fun message(text: String) {
        AlertDialog.Builder(this).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    private companion object {
        const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val MONTH = "month"
        const val SERIES = "series"
        const val SECTION = "section"
        const val BRAKES = "brakes"
        const val LIST = "list"
        val LISTS = listOf("Чётное, главный ход", "Нечётное, главный ход", "Чётное, ветка", "Нечётное, ветка")
    }
}
