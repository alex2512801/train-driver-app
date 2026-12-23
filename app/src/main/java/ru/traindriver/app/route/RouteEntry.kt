package ru.traindriver.app.route

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Одна запись маршрутного листа (экран "Маршруты" — RoutesActivity/RouteEntryActivity).
 * Набор полей и их названия — по образцу настоящего маршрутного листа, который прислал
 * машинист (файл "09._Сентябрь_2026_г..xlsx"): явка, приёмка/сдача электровоза, КП,
 * направление и т.д. Сам файл машинист присылал только как ОБРАЗЕЦ набора полей — он
 * специально попросил НЕ делать это похожим на таблицу-эксель, а отдельными окнами ввода
 * (та же цифровая клавиатура, что в "Ограничениях"/"Вводе координаты"), поэтому здесь это
 * обычный плоский набор строк, а не копия структуры xlsx.
 *
 * [direction] — НЕ ручной выбор (машинист: "чётно это уже само определяется") — вычисляется
 * автоматически из "откуда"/"куда" (по той же логике, что и DirectionSelection.picketsGrowing:
 * растут км от "откуда" к "куда" — чётное, убывают — нечётное), см.
 * RouteEntryActivity.recomputeDirection(). Тут просто хранится посчитанный результат, чтобы
 * список маршрутов (RoutesActivity) мог показать его, не пересчитывая заново.
 *
 * Транспорт (поезд/УАЗ) — это НЕ свойство самой поездки (машинист всегда ведёт поезд, это и
 * так понятно из факта поездки), а свойство ИМЕННО "следования пассажиром" (когда бригада
 * добирается до/от места работы не за управлением, а как пассажир — либо на поезде номером,
 * либо на машине УАЗ), поэтому passVehicle/passTrainNumber лежат внутри пассажирского блока,
 * отдельного "Транспорт"-раздела нет.
 *
 * Время хранится строкой "ЧЧ:ММ" (или "", если машинист это поле ещё не заполнил) —
 * это запись за прошедшую/текущую поездку, а не что-то, что нужно пересчитывать, валидировать
 * строже и т.п.
 */
data class RouteEntry(
    val id: Long,
    val dateMillis: Long,
    val yavka: String = "",
    val priemkaStart: String = "",
    val priemkaEnd: String = "",
    val kpVyhod: String = "",
    val kpZahod: String = "",
    val sdachaStart: String = "",
    val sdachaEnd: String = "",
    val sdachaFinal: String = "",
    val byStations: Boolean = true,
    val fromStation: String = "",
    val toStation: String = "",
    val fromKm: String = "",
    val toKm: String = "",
    val direction: Direction = Direction.EVEN,
    val passengerLeg: Boolean = false,
    val passYavka: String = "",
    val passSdacha: String = "",
    val passOtpravlenie: String = "",
    val passPribytie: String = "",
    val passVehicle: String = VEHICLE_TRAIN,
    val passTrainNumber: String = ""
) {
    companion object {
        const val VEHICLE_TRAIN = "Поезд"
        const val VEHICLE_CAR = "Авто (УАЗ)"
    }

    /** Короткая строка для строки списка в RoutesActivity. */
    fun summary(): String {
        val route = if (byStations) {
            "${fromStation.ifBlank { "?" }} → ${toStation.ifBlank { "?" }}"
        } else {
            "${fromKm.ifBlank { "?" }} км → ${toKm.ifBlank { "?" }} км"
        }
        val dirLabel = if (direction == Direction.EVEN) "чёт" else "нечёт"
        return "$route ($dirLabel)"
    }
}

/**
 * Хранилище записей маршрута — приватный JSON-файл в filesDir приложения (тот же приём, что
 * DataOverrideStore, только тут не "заводской файл + его обновление", а просто список всех
 * созданных машинистом записей).
 */
object RoutesStore {
    private const val FILE_NAME = "routes.json"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun loadAll(context: Context): List<RouteEntry> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        val array = JSONArray(f.readText(Charsets.UTF_8))
        return buildList(array.length()) {
            for (i in 0 until array.length()) add(fromJson(array.getJSONObject(i)))
        }.sortedByDescending { it.dateMillis }
    }

    fun find(context: Context, id: Long): RouteEntry? = loadAll(context).find { it.id == id }

    fun save(context: Context, entry: RouteEntry) {
        val all = loadAll(context).toMutableList()
        val idx = all.indexOfFirst { it.id == entry.id }
        if (idx >= 0) all[idx] = entry else all.add(entry)
        writeAll(context, all)
    }

    fun delete(context: Context, id: Long) {
        writeAll(context, loadAll(context).filterNot { it.id == id })
    }

    private fun writeAll(context: Context, list: List<RouteEntry>) {
        val array = JSONArray()
        for (e in list) array.put(toJson(e))
        file(context).writeText(array.toString(), Charsets.UTF_8)
    }

    private fun toJson(e: RouteEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("dateMillis", e.dateMillis)
        put("yavka", e.yavka)
        put("priemkaStart", e.priemkaStart)
        put("priemkaEnd", e.priemkaEnd)
        put("kpVyhod", e.kpVyhod)
        put("kpZahod", e.kpZahod)
        put("sdachaStart", e.sdachaStart)
        put("sdachaEnd", e.sdachaEnd)
        put("sdachaFinal", e.sdachaFinal)
        put("byStations", e.byStations)
        put("fromStation", e.fromStation)
        put("toStation", e.toStation)
        put("fromKm", e.fromKm)
        put("toKm", e.toKm)
        put("direction", if (e.direction == Direction.EVEN) "чётное" else "нечётное")
        put("passengerLeg", e.passengerLeg)
        put("passYavka", e.passYavka)
        put("passSdacha", e.passSdacha)
        put("passOtpravlenie", e.passOtpravlenie)
        put("passPribytie", e.passPribytie)
        put("passVehicle", e.passVehicle)
        put("passTrainNumber", e.passTrainNumber)
    }

    private fun fromJson(o: JSONObject): RouteEntry = RouteEntry(
        id = o.optLong("id"),
        dateMillis = o.optLong("dateMillis"),
        yavka = o.optString("yavka"),
        priemkaStart = o.optString("priemkaStart"),
        priemkaEnd = o.optString("priemkaEnd"),
        kpVyhod = o.optString("kpVyhod"),
        kpZahod = o.optString("kpZahod"),
        sdachaStart = o.optString("sdachaStart"),
        sdachaEnd = o.optString("sdachaEnd"),
        sdachaFinal = o.optString("sdachaFinal"),
        byStations = o.optBoolean("byStations", true),
        fromStation = o.optString("fromStation"),
        toStation = o.optString("toStation"),
        fromKm = o.optString("fromKm"),
        toKm = o.optString("toKm"),
        direction = if (o.optString("direction") == "нечётное") Direction.ODD else Direction.EVEN,
        passengerLeg = o.optBoolean("passengerLeg", false),
        passYavka = o.optString("passYavka"),
        passSdacha = o.optString("passSdacha"),
        passOtpravlenie = o.optString("passOtpravlenie"),
        passPribytie = o.optString("passPribytie"),
        passVehicle = o.optString("passVehicle", RouteEntry.VEHICLE_TRAIN),
        passTrainNumber = o.optString("passTrainNumber")
    )
}
