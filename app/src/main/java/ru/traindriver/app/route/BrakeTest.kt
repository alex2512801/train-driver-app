package ru.traindriver.app.route

import android.content.Context
import org.json.JSONArray

/** Один годный диапазон скорости пробы тормозов + с какого пути он действует, если это важно
 *  в этой точке (машинист про Туринскую: "когда с главного мы едем, у нас скорость тормозим
 *  45-50, когда с бокового скорость у нас 40... и говорить должна подсказка: внимание, впереди
 *  проба тормозов, с главного со скорости 45-50, с бокового 40 км в час") — см.
 *  [VoiceAnnouncer.playWithSpeedRanges]. [track] — null, когда путь не имеет значения (обычный
 *  случай, подавляющее большинство точек). [range] с равными границами (например 40..40) —
 *  такой диапазон на самом деле не диапазон, а одно число ("с бокового 40", не "с бокового
 *  40-40") — проговаривается один раз, см. [VoiceAnnouncer.playWithSpeedRanges]. */
data class BrakeTestSpeedRange(val range: IntRange, val track: String? = null)

/**
 * Точка пробы тормозов (ТЗ раздел 6, оповещение "Впереди проба тормозов!" за 2000 м до точки,
 * "...сдвоенного поезда!" — если [doubleTrain]). См. tools/parse_brake_tests.py, README шаг 5.
 *
 * [validSpeedRangesKmh] — годные диапазоны скорости для самой пробы (например 45-50 км/ч),
 * машинист: "впереди проба тормозов со скорости 45-50 км/ч" — голосовое оповещение называет их
 * вслух (см. VoiceAnnouncer.playWithSpeedRanges). Обычно один диапазон, но бывает несколько
 * (например 45-50, 55-60, 65-70 — тогда называются все подряд; либо разные диапазоны с разных
 * путей в одной и той же точке, см. [BrakeTestSpeedRange.track]).
 */
data class BrakeTest(
    val direction: Direction,
    val chainageM: Double,
    val doubleTrain: Boolean,
    val validSpeedRangesKmh: List<BrakeTestSpeedRange>
)

/** Читает brake_tests.json в список [BrakeTest]. valid_speed_ranges_kmh — элемент либо
 *  [from, to] (путь не важен), либо [from, to, "main"|"side"] (с главного/с бокового пути). */
object BrakeTestAssetLoader {

    fun loadBrakeTests(context: Context, assetFileName: String = "brake_tests.json"): List<BrakeTest> {
        val json = DataOverrideStore.readJson(context, assetFileName)
        val array = JSONArray(json)
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val direction = if (obj.getString("direction") == "even") Direction.EVEN else Direction.ODD
                val chainageM = ChainageFormatter.toMeters(obj.getInt("km"), obj.getInt("pk"))
                val rangesArray = obj.getJSONArray("valid_speed_ranges_kmh")
                val ranges = buildList(rangesArray.length()) {
                    for (j in 0 until rangesArray.length()) {
                        val tuple = rangesArray.getJSONArray(j)
                        val track = if (tuple.length() >= 3) tuple.getString(2) else null
                        add(BrakeTestSpeedRange(tuple.getInt(0)..tuple.getInt(1), track))
                    }
                }
                add(BrakeTest(direction, chainageM, obj.getBoolean("double_train"), ranges))
            }
        }
    }
}
