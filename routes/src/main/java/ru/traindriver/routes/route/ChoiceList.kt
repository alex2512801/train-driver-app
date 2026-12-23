package ru.traindriver.routes.route

import android.content.Context
import org.json.JSONArray

/** Список готовых значений для поля, которое в таблице машиниста выбирается, а не вписывается.
 *  Чего в списке нет, машинист добавляет сам ("Другой…"), и оно остаётся на следующие поездки. */
class ChoiceList(private val key: String, val title: String, private val builtIn: List<String>) {

    fun options(context: Context, current: String): List<String> = merge(builtIn, loadOwn(context), current)

    fun remember(context: Context, value: String) {
        val own = loadOwn(context)
        if (value.isBlank() || value in builtIn || value in own) return
        prefs(context).edit().putString(key, JSONArray(own + value).toString()).apply()
    }

    private fun loadOwn(context: Context): List<String> {
        val array = JSONArray(prefs(context).getString(key, "[]"))
        return List(array.length()) { array.getString(it) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("choice_lists", Context.MODE_PRIVATE)

    companion object {
        /** Названия — со слов машиниста; полный перечень из его таблицы ещё не сверен. */
        val SAFETY_DEVICES = ChoiceList("safety_device", "Прибор безопасности", listOf("БИЛ-УТ", "БИЛ-В", "КЛУБ-У"))
        val CARDS = ChoiceList("card", "Карта (ЕК)", listOf("ЕС82", "ЕС91"))

        /** [current] — уже записанное в поездке значение: оно не пропадает, даже если его нет в списках. */
        fun merge(builtIn: List<String>, own: List<String>, current: String): List<String> =
            (builtIn + own + current).filter { it.isNotBlank() }.distinct()
    }
}
