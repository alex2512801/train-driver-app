package ru.traindriver.routes.route

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Место, где на участке пробуют тормоза. [branch] нужна только за Карымской: там километры востока и юга одинаковые. */
data class BrakePlace(val even: Boolean, val km: String, val pk: String, val speed: String, val branch: String = "") {
    fun test() = BrakeTest(km, pk, speed)

    private val order get() = (km.toIntOrNull() ?: 0) * 100 + (pk.toIntOrNull() ?: 0)

    companion object {
        /** Первые места — из маршрутных листов машиниста; остальные он вписывает сам. */
        val FIRST = listOf(
            BrakePlace(true, "6209", "8", "60"), BrakePlace(true, "6250", "5", "60"), BrakePlace(true, "6464", "6", "60", LineStations.BRANCH_EAST),
            BrakePlace(false, "6424", "6", "60", LineStations.BRANCH_EAST), BrakePlace(false, "6390", "3", "60", LineStations.BRANCH_EAST),
            BrakePlace(false, "6333", "5", "60", LineStations.BRANCH_EAST), BrakePlace(false, "6271", "1", "60")
        )
        /** Дальше первой пробы не бывает: значит, своего места для этой станции в списке ещё нет. */
        private const val FAR_KM = 40

        fun needsBranch(km: String): Boolean = LineStations.needsBranch(km)

        /** В порядке, в каком их проезжают. */
        fun sorted(places: List<BrakePlace>, even: Boolean): List<BrakePlace> =
            places.filter { it.even == even }.sortedBy { if (even) it.order else -it.order }

        /** Первая проба после отправления; null — в списке её нет или направление ещё не известно. */
        fun first(places: List<BrakePlace>, trip: RouteEntry): BrakePlace? {
            val even = trip.isEven() ?: return null
            val from = trip.startKm() ?: return null
            val to = trip.endKm() ?: return null
            val branch = trip.lineBranch()
            return sorted(places, even).firstOrNull { place ->
                val km = place.km.toIntOrNull() ?: return@firstOrNull false
                val ahead = if (even) km - from else from - km
                ahead >= 0 && km in minOf(from, to)..maxOf(from, to) && (place.branch.isEmpty() || place.branch == branch)
            }?.takeIf { kotlin.math.abs(it.km.toInt() - from) <= FAR_KM }
        }

        /** Поменяли "откуда" или "куда" — подставить первую пробу. Вписанное и исправленное машинистом не трогается. */
        fun fill(places: List<BrakePlace>, old: RouteEntry, new: RouteEntry): RouteEntry {
            fun suggested(trip: RouteEntry) = listOfNotNull(first(places, trip)?.test())
            val same = listOf(old, new).map { listOf(it.fromStation, it.toStation, it.lineBranch()) }.distinct().size == 1
            return if (same || new.brakeTests.isNotEmpty() && new.brakeTests != suggested(old)) new else new.copy(brakeTests = suggested(new))
        }
    }
}

/** Список мест хранится на телефоне; пока его не меняли, это [BrakePlace.FIRST]. */
object BrakePlaceStore {
    private const val KEY = "places"

    fun load(context: Context): List<BrakePlace> {
        val array = JSONArray(prefs(context).getString(KEY, null) ?: return BrakePlace.FIRST)
        return List(array.length()) { i -> array.getJSONObject(i).let { BrakePlace(it.getBoolean("even"), it.getString("km"), it.getString("pk"), it.getString("speed"), it.optString("branch")) } }
    }

    fun save(context: Context, places: List<BrakePlace>) {
        val array = JSONArray(places.distinct().map { JSONObject().put("even", it.even).put("km", it.km).put("pk", it.pk).put("speed", it.speed).put("branch", it.branch) })
        prefs(context).edit().putString(KEY, array.toString()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("brake_places", Context.MODE_PRIVATE)
}
