package ru.traindriver.app.route

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Один счётчик электроэнергии (тяга или рекуперация) — показания "принято"/"сдано" (ТЗ —
 *  образец из маршрутного листа, строки '"тяга" 1-4 сек'/'"рекуп" 1-4 сек'). */
data class EnergyMeter(val prinyato: String = "", val sdano: String = "")

/** Одна остановка в пути следования — станция/км + время прибытия/отправления (ТЗ — образец
 *  из маршрутного листа, строки "станция или км"/приб/отпр/простой). */
data class Stop(val place: String = "", val arrival: String = "", val departure: String = "")

/**
 * Одна запись маршрутного листа (экран "Маршруты" — RoutesActivity/RouteEntryActivity).
 * Набор полей и их названия — по образцу настоящего маршрутного листа, который прислал
 * машинист (файл "09._Сентябрь_2026_г..xlsx"). Сам файл машинист присылал только как
 * ОБРАЗЕЦ набора полей — он специально попросил НЕ делать это похожим на таблицу-эксель
 * (это обычный плоский набор строк, не копия структуры xlsx), а отдельными окнами ввода
 * (та же цифровая клавиатура, что в "Ограничениях"/"Вводе координаты") — и машинист ещё раз
 * уточнил: НЕ одной длинной формой, а отдельными вкладками-кнопками (RouteEntryActivity —
 * хаб с кнопками "Приёмка"/"Электроэнергия"/"В пути следования"/"Следование пассажиром",
 * каждая — свой Activity, см. RouteDraftStore про то, как они делят один черновик записи).
 *
 * Поля сгруппированы в компенте по тем же четырём вкладкам:
 *  - Приёмка: явка, начало/окончание приёмки эл-за, выход КП + сами данные электровоза
 *    (№, серия, вес, оси, усл. длина — серия та же, что в LocomotiveTable).
 *  - Электроэнергия: по 4 счётчика тяги и 4 счётчика рекуперации, "принято"/"сдано" каждый.
 *  - В пути следования: сам маршрут (откуда-куда/направление) + список остановок + вход
 *    в депо (заход КП, сдача электровоза, сдача окончательная — хвост поездки).
 *  - Следование пассажиром: когда бригада едет не за управлением, а как пассажир — своё
 *    время (явка/сдача/отправление/прибытие) + способ (поезд № или УАЗ).
 *
 * [direction] — НЕ ручной выбор (машинист: "чётно это уже само определяется") — вычисляется
 * автоматически из "откуда"/"куда" (по той же логике, что и DirectionSelection.picketsGrowing:
 * растут км от "откуда" к "куда" — чётное, убывают — нечётное).
 *
 * Время хранится строкой "ЧЧ:ММ" (или "", если машинист это поле ещё не заполнил).
 */
data class RouteEntry(
    val id: Long,
    val dateMillis: Long,
    // Приёмка
    val yavka: String = "",
    val priemkaStart: String = "",
    val priemkaEnd: String = "",
    val kpVyhod: String = "",
    val locoNumber: String = "",
    val locoSeries: String = "",
    val bruttoT: String = "",
    val nettoT: String = "",
    val axles: String = "",
    val condLength: String = "",
    // Электроэнергия
    val tractionMeters: List<EnergyMeter> = List(4) { EnergyMeter() },
    val regenMeters: List<EnergyMeter> = List(4) { EnergyMeter() },
    // В пути следования
    val byStations: Boolean = true,
    val fromStation: String = "",
    val toStation: String = "",
    val fromKm: String = "",
    val toKm: String = "",
    val direction: Direction = Direction.EVEN,
    val stops: List<Stop> = emptyList(),
    val kpZahod: String = "",
    val sdachaStart: String = "",
    val sdachaEnd: String = "",
    val sdachaFinal: String = "",
    // Следование пассажиром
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

    private fun meterToJson(m: EnergyMeter): JSONObject = JSONObject().apply {
        put("p", m.prinyato)
        put("s", m.sdano)
    }

    private fun meterFromJson(o: JSONObject): EnergyMeter = EnergyMeter(o.optString("p"), o.optString("s"))

    private fun metersToJson(list: List<EnergyMeter>): JSONArray {
        val array = JSONArray()
        for (m in list) array.put(meterToJson(m))
        return array
    }

    private fun metersFromJson(array: JSONArray, count: Int): List<EnergyMeter> =
        buildList(count) {
            for (i in 0 until count) {
                add(if (i < array.length()) meterFromJson(array.getJSONObject(i)) else EnergyMeter())
            }
        }

    private fun stopToJson(s: Stop): JSONObject = JSONObject().apply {
        put("place", s.place)
        put("arrival", s.arrival)
        put("departure", s.departure)
    }

    private fun stopFromJson(o: JSONObject): Stop =
        Stop(o.optString("place"), o.optString("arrival"), o.optString("departure"))

    private fun toJson(e: RouteEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("dateMillis", e.dateMillis)
        put("yavka", e.yavka)
        put("priemkaStart", e.priemkaStart)
        put("priemkaEnd", e.priemkaEnd)
        put("kpVyhod", e.kpVyhod)
        put("locoNumber", e.locoNumber)
        put("locoSeries", e.locoSeries)
        put("bruttoT", e.bruttoT)
        put("nettoT", e.nettoT)
        put("axles", e.axles)
        put("condLength", e.condLength)
        put("tractionMeters", metersToJson(e.tractionMeters))
        put("regenMeters", metersToJson(e.regenMeters))
        put("byStations", e.byStations)
        put("fromStation", e.fromStation)
        put("toStation", e.toStation)
        put("fromKm", e.fromKm)
        put("toKm", e.toKm)
        put("direction", if (e.direction == Direction.EVEN) "чётное" else "нечётное")
        val stopsArray = JSONArray()
        for (s in e.stops) stopsArray.put(stopToJson(s))
        put("stops", stopsArray)
        put("kpZahod", e.kpZahod)
        put("sdachaStart", e.sdachaStart)
        put("sdachaEnd", e.sdachaEnd)
        put("sdachaFinal", e.sdachaFinal)
        put("passengerLeg", e.passengerLeg)
        put("passYavka", e.passYavka)
        put("passSdacha", e.passSdacha)
        put("passOtpravlenie", e.passOtpravlenie)
        put("passPribytie", e.passPribytie)
        put("passVehicle", e.passVehicle)
        put("passTrainNumber", e.passTrainNumber)
    }

    private fun fromJson(o: JSONObject): RouteEntry {
        val stopsArray = o.optJSONArray("stops") ?: JSONArray()
        val stops = buildList(stopsArray.length()) {
            for (i in 0 until stopsArray.length()) add(stopFromJson(stopsArray.getJSONObject(i)))
        }
        return RouteEntry(
            id = o.optLong("id"),
            dateMillis = o.optLong("dateMillis"),
            yavka = o.optString("yavka"),
            priemkaStart = o.optString("priemkaStart"),
            priemkaEnd = o.optString("priemkaEnd"),
            kpVyhod = o.optString("kpVyhod"),
            locoNumber = o.optString("locoNumber"),
            locoSeries = o.optString("locoSeries"),
            bruttoT = o.optString("bruttoT"),
            nettoT = o.optString("nettoT"),
            axles = o.optString("axles"),
            condLength = o.optString("condLength"),
            tractionMeters = metersFromJson(o.optJSONArray("tractionMeters") ?: JSONArray(), 4),
            regenMeters = metersFromJson(o.optJSONArray("regenMeters") ?: JSONArray(), 4),
            byStations = o.optBoolean("byStations", true),
            fromStation = o.optString("fromStation"),
            toStation = o.optString("toStation"),
            fromKm = o.optString("fromKm"),
            toKm = o.optString("toKm"),
            direction = if (o.optString("direction") == "нечётное") Direction.ODD else Direction.EVEN,
            stops = stops,
            kpZahod = o.optString("kpZahod"),
            sdachaStart = o.optString("sdachaStart"),
            sdachaEnd = o.optString("sdachaEnd"),
            sdachaFinal = o.optString("sdachaFinal"),
            passengerLeg = o.optBoolean("passengerLeg", false),
            passYavka = o.optString("passYavka"),
            passSdacha = o.optString("passSdacha"),
            passOtpravlenie = o.optString("passOtpravlenie"),
            passPribytie = o.optString("passPribytie"),
            passVehicle = o.optString("passVehicle", RouteEntry.VEHICLE_TRAIN),
            passTrainNumber = o.optString("passTrainNumber")
        )
    }
}

/**
 * Черновик записи, пока машинист переходит между вкладками "Нового маршрута" (Приёмка/
 * Электроэнергия/В пути следования/Следование пассажиром) — каждая вкладка читает и
 * дописывает именно в этот объект, а не сохраняет в RoutesStore напрямую; в RoutesStore запись
 * попадает только по кнопке "Сохранить" на хабе (RouteEntryActivity). Тот же приём, что
 * ManualPositionStore/RestrictionsStore — простой in-memory объект на время навигации между
 * экранами одного процесса, не SharedPreferences.
 */
object RouteDraftStore {
    var draft: RouteEntry? = null
}
