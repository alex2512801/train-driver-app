package ru.traindriver.routes.route

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Место, где на перегоне [section] пробуют тормоза. [branch] нужна только за Карымской: там километры востока и юга
 *  одинаковые. [table] — скорости, как они записаны в таблице ("55/60"), [speed] — та, что впишется в поездку.
 *  [doubled] — место только для сдвоенного поезда. */
data class BrakePlace(
    val even: Boolean, val km: String, val pk: String, val speed: String, val branch: String = "",
    val section: String = "", val table: String = "", val doubled: Boolean = false
) {
    fun test() = BrakeTest(km, pk, speed)

    val isSouth get() = branch == LineStations.BRANCH_SOUTH
    val point get() = "$km км $pk пк"
    val title get() = section + if (doubled) (if (section.isEmpty()) "сдвоенный" else " (сдвоенный)") else ""
    val speeds get() = table.ifEmpty { speed }

    private val order get() = (km.toIntOrNull() ?: 0) * 100 + (pk.toIntOrNull() ?: 0)

    fun isSamePoint(other: BrakePlace) = even == other.even && km == other.km && pk == other.pk && branch == other.branch && doubled == other.doubled

    companion object {
        /** Таблица проб тормозов машиниста: направление|линия|1 или 2 (сдвоенный)|перегон|км|пикет|скорость. */
        fun parse(text: String): List<BrakePlace> = text.lines().filter { it.isNotBlank() }.map { line ->
            val (even, side, trains, section, km) = line.split('|')
            val (pk, table) = line.split('|').drop(PK_COLUMN)
            val branch = when (side) { "S" -> LineStations.BRANCH_SOUTH; "E" -> LineStations.BRANCH_EAST; else -> "" }
            BrakePlace(even == "+", km, pk, speed(table), branch, section, table, trains == "2")
        }

        /** "55/60" — 60: так машинист пишет в маршрутном листе. Если скоростей на выбор несколько, впишет сам. */
        private fun speed(table: String): String {
            val pairs = Regex("(\\d+)/(\\d+)").findAll(table).map { it.groupValues[2] }.toList()
            return pairs.singleOrNull() ?: ""
        }

        private const val PK_COLUMN = 5

        fun needsBranch(km: String): Boolean = LineStations.needsBranch(km)

        /** В порядке, в каком их проезжают. */
        fun sorted(places: List<BrakePlace>, even: Boolean): List<BrakePlace> =
            places.filter { it.even == even }.sortedBy { if (even) it.order else -it.order }

        /** Все места по дороге; null — направление ещё не известно. */
        fun onTheWay(places: List<BrakePlace>, trip: RouteEntry): List<BrakePlace>? {
            val even = trip.isEven() ?: return null
            val from = trip.startKm() ?: return null
            val to = trip.endKm() ?: return null
            val branch = trip.lineBranch()
            return sorted(places, even).filter { place ->
                place.km.toIntOrNull()?.let { it in minOf(from, to)..maxOf(from, to) } == true && (place.branch.isEmpty() || place.branch == branch)
            }
        }

        /** Первая проба после отправления; места для сдвоенных сами не вписываются — какой поезд, программа не знает. */
        fun first(places: List<BrakePlace>, trip: RouteEntry): BrakePlace? = onTheWay(places, trip)?.firstOrNull { !it.doubled }

        /** Поменяли "откуда" или "куда" — подставить первую пробу. Вписанное и исправленное машинистом не трогается. */
        fun fill(places: List<BrakePlace>, old: RouteEntry, new: RouteEntry): RouteEntry {
            fun suggested(trip: RouteEntry) = listOfNotNull(first(places, trip)?.test())
            val same = listOf(old, new).map { listOf(it.fromStation, it.toStation, it.lineBranch()) }.distinct().size == 1
            return if (same || new.brakeTests.isNotEmpty() && new.brakeTests != suggested(old)) new else new.copy(brakeTests = suggested(new))
        }
    }
}

/** Список мест хранится на телефоне; пока его не меняли, это таблица из программы. */
object BrakePlaceStore {
    private const val KEY = "places"
    private const val TABLE = "table"
    /** Места, с которых список начинался в 1.57: теперь они есть в таблице. */
    private val OLD = setOf("6209/8", "6250/5", "6464/6", "6424/6", "6390/3", "6333/5", "6271/1")
    private var first: List<BrakePlace>? = null

    private fun first(context: Context): List<BrakePlace> =
        first ?: BrakePlace.parse(context.assets.open("brake_places.csv").bufferedReader().use { it.readText() }).also { first = it }

    fun load(context: Context): List<BrakePlace> {
        val array = JSONArray(prefs(context).getString(KEY, null) ?: return first(context))
        val saved = List(array.length()) { i ->
            array.getJSONObject(i).let {
                BrakePlace(it.getBoolean("even"), it.getString("km"), it.getString("pk"), it.getString("speed"), it.optString("branch"),
                    it.optString("section"), it.optString("table"), it.optBoolean("doubled"))
            }
        }
        if (prefs(context).getBoolean(TABLE, false)) return saved
        // Список из 1.57: к таблице добавляется то, что машинист вписал сам.
        return first(context) + saved.filter { own -> "${own.km}/${own.pk}" !in OLD && first(context).none { it.isSamePoint(own) } }
    }

    fun save(context: Context, places: List<BrakePlace>) {
        val array = JSONArray(places.distinct().map {
            JSONObject().put("even", it.even).put("km", it.km).put("pk", it.pk).put("speed", it.speed).put("branch", it.branch)
                .put("section", it.section).put("table", it.table).put("doubled", it.doubled)
        })
        prefs(context).edit().putString(KEY, array.toString()).putBoolean(TABLE, true).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("brake_places", Context.MODE_PRIVATE)
}
