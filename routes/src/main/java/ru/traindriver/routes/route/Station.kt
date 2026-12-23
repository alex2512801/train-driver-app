package ru.traindriver.routes.route

import android.content.Context
import org.json.JSONArray

/**
 * Станция (название + позиция в метрах от начала пути) — для автоматического определения
 * направления в RouteJourneyActivity (см. doc-комментарий в RouteEntry.kt). Упрощённая версия
 * загрузчика станций из приложения "Ведение поезда" (там он ещё умеет читать обновлённые с
 * устройства файлы через DataOverrideStore — тут это не нужно, станции тут только для
 * сравнения "откуда"/"куда", без привязки к обновляемой базе данных).
 */
data class Station(val name: String, val chainageM: Double)

object StationAssetLoader {

    fun loadStations(context: Context, assetFileName: String = "track_stations.json"): List<Station> {
        val json = context.assets.open(assetFileName).use { it.reader(Charsets.UTF_8).readText() }
        val array = JSONArray(json)
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val km = obj.getInt("km")
                val pk = obj.getInt("pk")
                val chainageM = km * 1000.0 + (pk - 1) * 100.0
                add(Station(obj.getString("name"), chainageM))
            }
        }.distinctBy { it.name }
    }
}
