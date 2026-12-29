package ru.traindriver.routes.route

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Место, где на перегоне [section] пробуют тормоза. [branch] нужна только за Карымской: там километры востока и юга
 *  одинаковые. [speed] — "55/60"; пусто, если в таблице скоростей несколько, все они — в [table]. */
data class BrakePlace(
    val even: Boolean, val km: String, val pk: String, val speed: String, val branch: String = "",
    val section: String = "", val table: String = ""
) {
    fun test(speed: String = this.speed) = BrakeTest(km, pk, speed)

    val isSouth get() = branch == LineStations.BRANCH_SOUTH
    val point get() = "$km км $pk пк"
    val speeds get() = speed.ifEmpty { table }

    /** Скорости на выбор: подпись и то, что впишется; "гл. 45/50 бок. 40" — "гл. 45/50" и "бок. 40". */
    fun choices(): List<Pair<String, String>> =
        if (speed.isNotEmpty()) emptyList() else CHOICE.findAll(table).map { it.value to it.groupValues[1] }.toList()

    private val order get() = (km.toIntOrNull() ?: 0) * 100 + (pk.toIntOrNull() ?: 0)

    fun isSamePoint(other: BrakePlace) = even == other.even && km == other.km && pk == other.pk && branch == other.branch

    companion object {
        private val CHOICE = Regex("(?:(?:гл|бок)\\. )?(\\d+(?:/\\d+)?)")
        private val ONE_SPEED = Regex("\\d+(/\\d+)?")

        /** Таблица проб тормозов машиниста: направление|линия|перегон|км|пикет|скорость. */
        fun parse(text: String): List<BrakePlace> = text.lines().filter { it.isNotBlank() }.map { line ->
            val (even, side, section, km, pk) = line.split('|')
            val branch = when (side) { "S" -> LineStations.BRANCH_SOUTH; "E" -> LineStations.BRANCH_EAST; else -> "" }
            of(even == "+", km, pk, line.substringAfterLast('|'), branch, section)
        }

        fun of(even: Boolean, km: String, pk: String, table: String, branch: String, section: String) =
            if (ONE_SPEED.matches(table)) BrakePlace(even, km, pk, table, branch, section) else BrakePlace(even, km, pk, "", branch, section, table)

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

        /** Первая проба после отправления. */
        fun first(places: List<BrakePlace>, trip: RouteEntry): BrakePlace? = onTheWay(places, trip)?.firstOrNull()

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
    /** Отметка "для сдвоенного поезда" была только в 1.58; такие места из таблицы машинист попросил убрать. */
    private const val DOUBLED = "doubled"
    /** Места, с которых список начинался в 1.57: теперь они есть в таблице. */
    private val OLD = setOf("6209/8", "6250/5", "6464/6", "6424/6", "6390/3", "6333/5", "6271/1")
    private var first: List<BrakePlace>? = null

    private fun first(context: Context): List<BrakePlace> =
        first ?: BrakePlace.parse(context.assets.open("brake_places.csv").bufferedReader().use { it.readText() }).also { first = it }

    fun load(context: Context): List<BrakePlace> {
        val array = JSONArray(prefs(context).getString(KEY, null) ?: return first(context))
        val saved = List(array.length()) { array.getJSONObject(it) }.filterNot { it.has(DOUBLED) && it.getBoolean(DOUBLED) && it.getString("table").isNotEmpty() }.map {
            val place = BrakePlace(it.getBoolean("even"), it.getString("km"), it.getString("pk"), it.getString("speed"), it.optString("branch"), it.optString("section"), it.optString("table"))
            // В 1.58 у нетронутого места вместо "55/60" вписывалось 60.
            if (it.has(DOUBLED) && place.table.isNotEmpty()) BrakePlace.of(place.even, place.km, place.pk, place.table, place.branch, place.section) else place
        }
        if (prefs(context).getBoolean(TABLE, false)) return saved
        // Список из 1.57: к таблице добавляется то, что машинист вписал сам.
        return first(context) + saved.filter { own -> "${own.km}/${own.pk}" !in OLD && first(context).none { it.isSamePoint(own) } }
    }

    fun save(context: Context, places: List<BrakePlace>) {
        val array = JSONArray(places.distinct().map {
            JSONObject().put("even", it.even).put("km", it.km).put("pk", it.pk).put("speed", it.speed).put("branch", it.branch)
                .put("section", it.section).put("table", it.table)
        })
        prefs(context).edit().putString(KEY, array.toString()).putBoolean(TABLE, true).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("brake_places", Context.MODE_PRIVATE)
}
