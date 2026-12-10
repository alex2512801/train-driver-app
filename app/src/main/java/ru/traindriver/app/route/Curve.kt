package ru.traindriver.app.route

import android.content.Context
import org.json.JSONArray

/**
 * Одна кривая пути (участок с радиусом поворота) — машинист прислал 02_Кривые.xlsx и попросил
 * показать её "как у навигаторов... сверху показывало как мы едем по кривым" (CurveIndicatorView).
 * Радиус в данных не зависит от направления движения (физическая кривизна одна и та же что
 * туда, что обратно) — в отличие от SpeedLimit, здесь одна запись на кривую, без привязки к
 * направлению.
 *
 * Данных о СТОРОНЕ поворота (влево/вправо) в присланном файле нет вообще — только радиус и
 * границы участка, поэтому индикатор показывает лишь КРУТИЗНУ кривой (чем меньше радиус, тем
 * круче), не сторону.
 */
data class Curve(val startM: Double, val endM: Double, val radiusM: Int) {
    fun contains(meters: Double): Boolean = meters >= startM && meters < endM
}

/** Читает curves.json/curves_borzya.json в список [Curve]. */
object CurveAssetLoader {

    fun loadCurves(context: Context, assetFileName: String = "curves.json"): List<Curve> {
        val json = DataOverrideStore.readJson(context, assetFileName)
        val array = JSONArray(json)
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                add(
                    Curve(
                        startM = obj.getDouble("start_m"),
                        endM = obj.getDouble("end_m"),
                        radiusM = obj.getInt("radius_m")
                    )
                )
            }
        }
    }
}

/** Ищет действующую кривую в точке пути — самую узкую подходящую, если несколько пересекаются
 *  (та же логика, что и у SpeedLimitResolver — общая запись на перегон + более узкие внутри). */
class CurveResolver(private val curves: List<Curve>) {
    fun curveAt(meters: Double): Curve? =
        curves.asSequence().filter { it.contains(meters) }.minByOrNull { it.endM - it.startM }
}
