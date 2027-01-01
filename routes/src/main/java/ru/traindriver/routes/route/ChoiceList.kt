package ru.traindriver.routes.route

import android.content.Context
import android.text.InputType
import org.json.JSONArray
import ru.traindriver.routes.BuildConfig

/** Список готовых значений для поля, которое в таблице машиниста выбирается, а не вписывается
 *  (лист "Данные"). Чего в списке нет, машинист добавляет сам ("Другой…"); если задан [key],
 *  добавленное остаётся в списке и на следующие поездки. */
class ChoiceList(
    private val key: String?,
    val title: String,
    internal val builtIn: List<String>,
    /** Какими буквами телефон предлагает писать своё значение. */
    val capitalization: Int = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS,
    /** Как привести вписанное к обычному виду. */
    val format: (String) -> String = { it.trim() }
) {

    fun options(context: Context, current: String): List<String> = merge(builtIn, loadOwn(context).map(format), format(current))

    fun remember(context: Context, value: String) {
        val own = loadOwn(context)
        if (key == null || value.isBlank() || value in builtIn || value in own) return
        prefs(context).edit().putString(key, JSONArray(own + value).toString()).apply()
    }

    private fun loadOwn(context: Context): List<String> {
        if (key == null) return emptyList()
        val array = JSONArray(prefs(context).getString(key, "[]"))
        return List(array.length()) { array.getString(it) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("choice_lists", Context.MODE_PRIVATE)

    companion object {
        /** Номера приборов машиниста: в сборке для других их нет. */
        private fun own(vararg numbers: String) = if (BuildConfig.OWN_TABLE) numbers.toList() else emptyList()

        val SAFETY_DEVICES = ChoiceList(
            "safety_device", "Прибор безопасности",
            listOf("БИЛ-УТ", "КИО-САУТ", "БУ-3ПА", "БИЛ-В", "БУ-3П", "СЛ", "БИЛ-У", "БР-2")
        )
        val CASSETTES = ChoiceList("cassette", "Кассета", own("1148637", "16109821", "10386", "11119"))
        val USAVP = ChoiceList("usavp", "УСАВП", own("1808825", "1667348") + listOf("неисправен", "отсутствует"))
        val DEPOTS = ChoiceList(
            "depot", "Депо приписки",
            listOf(
                "ТЧЭ-3 Чита Заб ж.д.", "ТЧЭ-2 Н-Удинск В-С ж.д.", "ТЧЭ-7 Улан-Удэ В-С ж.д.",
                "ТЧЭ-1 Боготол Кяр ж.д.", "ТЧЭ-3 Иланская Кяр ж.д.", "ТЧЭ-6 Могоча Заб ж.д.",
                "ТЧЭ-9 Магдагачи Заб ж.д.", "ТЧЭ-2 Хабаровск Д-В ж.д.", "ТЧЭ-11 Белогорск Заб ж.д.",
                "ТЧЭ-5 Иркутск В-С ж.д.", "ТЧЭ-9 Вихоревка В-С ж.д.", "ТЧЭ-5 Карталы Ю-У ж.д.",
                "ТЧЭ-8 Смоляниново Д-В ж.д.", "ТЧЭ-7 Абакан Кяр ж.д.", "ТЧЭ-12 Северобайкальск В-С ж.д."
            )
        )
        private val CREW_ROLES = listOf("ТЧЭ-3", "ТЧЭ-1", "ТЧЭ-14", "ТЧЭ-13", "ТЧП-78", "ТЧЭ-5", "ТЧЭ-6", RouteEntry.ROLE_WARMER)
        val HANDOVER_ROLES = ChoiceList("handover_role", "Кто сдал", CREW_ROLES)
        val RECEIVER_ROLES = ChoiceList("handover_role", "Кто принял", CREW_ROLES)
        val ASSISTANTS = ChoiceList(
            "assistant", "Помощник машиниста", emptyList(), InputType.TYPE_TEXT_FLAG_CAP_WORDS, PersonName::format
        )
        val SERIES = ChoiceList("series", "Серия электровоза", LocomotiveTable.SERIES)
        val TRACTION_KINDS = ChoiceList(null, "Вид следования", TractionLeg.KINDS)
        val ORDER_SUBJECTS = ChoiceList(
            "order_subject", "На что приказ",
            listOf(
                "на накладн. время", "отпр. св. 2-х часов", "отпр. св. 3-х часов", "на 12 часов",
                "св. 12-ти часов", "на след. пассажиром", "на ВСЦ ведущим", "на ВСЦ ведомым",
                "отдых св. 100%", "на след. без кассеты рег-ии", "на объединение", "на разъединение",
                "на посадку л/б", "на высадку л/б", "отмена л/б", "отправл. при запр. сигн."
            ), capitalization = 0
        )

        /** Карты меняются каждый месяц, поэтому вписанная вручную на другие поездки не переносится. */
        fun cards(dateMillis: Long) =
            ChoiceList(null, "Карта (ЕК)", cardsForMonth(MoscowTime.format("M").format(dateMillis).toInt()))

        /** Карты месяца поездки, затем прошлого месяца — как в таблице: "ЕС" + знак месяца
         *  (1-9, октябрь А, ноябрь В, декабрь С — буквы русские) + номер 0-3. */
        fun cardsForMonth(month: Int): List<String> {
            val previous = if (month == 1) 12 else month - 1
            return listOf(month, previous).flatMap { m -> (0..3).map { "ЕС${"123456789АВС"[m - 1]}$it" } }
        }

        /** [current] — уже записанное в поездке значение: оно не пропадает, даже если его нет в списках. */
        fun merge(builtIn: List<String>, own: List<String>, current: String): List<String> =
            (builtIn + own + current).filter { it.isNotBlank() }.distinct()
    }
}
