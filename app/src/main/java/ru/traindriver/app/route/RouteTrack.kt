package ru.traindriver.app.route

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Полилиния железнодорожного пути с накопленным километражем (пикетажем) вдоль неё.
 *
 * Линия строится из точек, выгруженных из OpenStreetMap/GPS-трека (см. ТЗ, раздел 1), для
 * реального маршрута. Калибровка в "настоящий" км РЖД — КУСОЧНО-ЛИНЕЙНАЯ по [anchors]
 * (физическая точка lat/lon + её настоящий км), а не единый коэффициент растяжения на весь
 * маршрут (как было раньше, см. ниже) — машинист прислал набор данных ("zabaikalskaya"-архив)
 * с опорными точками через каждые ~15км вместо прежних трёх на весь маршрут.
 *
 * ВАЖНО: сами собственные "real_km_marker" из этого архива для [anchors] НЕ использованы —
 * машинист нашёл, что профиль/уклон на реальном устройстве совсем не совпадает с режимной
 * картой, местами на 2+ км ("вообще никаких совпадений... врёт на 2,5 километра"). Причина
 * найдена: расстояние вдоль присланной трассы (route.csv) и "real_km_marker" из того же архива
 * расходятся друг с другом НАКОПИТЕЛЬНО — на старте почти совпадают, к концу 650-километрового
 * маршрута расхождение доходит до 5-6 км (разная точность/метод измерения на разных частях
 * оцифрованной трассы). Вместо этого [anchors] построены ПО ИМЕНИ СТАНЦИИ — для каждой станции
 * из присланного архива, чьё имя совпало с уже десятки раз проверенным машинистом км+пк станции
 * из track_stations.json (35 совпадающих названий на весь главный маршрут), опорной точкой
 * калибровки стала (её физическая позиция, этот проверенный км+пк) — это даёт точное совпадение
 * ровно в станциях и пренебрежимо малую (не накопительную) ошибку между ними, в отличие от
 * единого коэффициента на весь маршрут (остаточная ошибка в нём доходила до 400+ м на некоторых
 * перегонах) и от немодифицированных "real_km_marker" (см. выше).
 *
 * [anchors] хранят СОБСТВЕННУЮ физическую позицию (lat/lon), а не заранее посчитанный пикетаж
 * по этой линии — раз опорная точка проецируется на [rawPoints] заново при каждой пересборке
 * (см. [RouteTrack] init), обновление ОДНОГО ТОЛЬКО файла точек маршрута или ОДНОГО ТОЛЬКО
 * файла опорных точек через "База данных" не рассинхронизирует калибровку: оба пересчитываются
 * друг относительно друга заново при каждой загрузке (см. MainActivity.reloadRouteData).
 *
 * @param rawPoints точки пути по порядку, от начала маршрута к концу.
 * @param anchors опорные точки калибровки (минимум 2) — реальная физическая точка (lat/lon) и
 *   её настоящий пикетаж (в метрах от начала нумерации РЖД, НЕ от начала этого файла).
 */
class RouteTrack(
    rawPoints: List<LatLon>,
    anchors: List<RouteAnchor>
) {

    /** Опорная точка калибровки — см. doc-комментарий класса. */
    data class RouteAnchor(val lat: Double, val lon: Double, val realChainageM: Double)

    private class Node(val lat: Double, val lon: Double, val rawChainageM: Double)

    private val refLat = rawPoints.first().lat
    private val refLon = rawPoints.first().lon
    private val metersPerDegLat = 111_320.0
    private val metersPerDegLon = 111_320.0 * cos(Math.toRadians(refLat))

    private val nodes: List<Node>

    // (сырой пикетаж по этой линии, настоящий пикетаж) — отсортировано по сырому, см.
    // doc-комментарий класса про кусочно-линейную калибровку.
    private val calibration: List<Pair<Double, Double>>

    // Последняя найденная позиция (СЫРОЙ, некалиброванный пикетаж) — только для живого
    // слежения за GPS через [chainageMetersFor] (см. doc-комментарий там же). null — ни одного
    // живого вызова ещё не было (свежий экземпляр, см. MainActivity.reloadRouteData — пересобирается
    // заново при любом обновлении данных) — тогда ищем по всей линии, как раньше.
    private var lastRawChainageM: Double? = null

    init {
        require(rawPoints.size >= 2) { "Маршрут должен содержать минимум 2 точки" }
        require(anchors.size >= 2) { "Нужно минимум 2 опорные точки калибровки" }

        var chainage = 0.0
        val built = mutableListOf(Node(rawPoints[0].lat, rawPoints[0].lon, chainage))
        for (i in 1 until rawPoints.size) {
            val prev = toXY(rawPoints[i - 1].lat, rawPoints[i - 1].lon)
            val cur = toXY(rawPoints[i].lat, rawPoints[i].lon)
            chainage += distance(prev, cur)
            built.add(Node(rawPoints[i].lat, rawPoints[i].lon, chainage))
        }
        nodes = built

        calibration = anchors
            .map { rawChainageFor(it.lat, it.lon) to it.realChainageM }
            .sortedBy { it.first }
    }

    /** Пикетаж последней точки маршрута (в метрах, настоящий — после калибровки). */
    val endChainageM: Double get() = toReal(nodes.last().rawChainageM)

    /**
     * Точка "дороги впереди/позади" для индикатора кривых (CurveIndicatorView, машинист: "как
     * вроде вот в Double GIS... стрелка всегда смотрит вверх, а дорога... показывает, в какую
     * сторону мы будем сейчас поворачивать"). [xM]/[yM] — МЕСТНЫЕ координаты в метрах, в системе
     * отсчёта, повёрнутой так, чтобы курс поезда В ТЕКУЩЕЙ ТОЧКЕ смотрел строго вверх (+Y) —
     * см. [previewPath]. Поворот ВПРАВО по ходу движения даёт xM>0 (и наоборот), т.к. toXY даёт
     * (восток,север), а базис (hy,-hx)/(hx,hy) для курса h=(hx,hy) — ровно это (проверено на
     * примере: курс на север (0,1), смещение на восток (dx>0) → xM=dx>0 — вправо). [curveSeverity]
     * — 0..1, подтягивается снаружи (curves.json, через переданный [curveSeverityAt]), а не
     * считается по кривизне самой линии — та более шумная (линия — цифровая трасса, не точная
     * геометрия пути), а числа в curves.json уже проверенные настоящие радиусы.
     */
    data class PreviewPoint(val xM: Double, val yM: Double, val curveSeverity: Double)

    /**
     * Форма пути вокруг позиции [currentRealM] — [lookbehindM] назад и [lookaheadM] вперёд ПО
     * ХОДУ ДВИЖЕНИЯ ([forward] — чётное/растущий пикетаж или нет, см. DirectionSelection.
     * picketsGrowing), для отрисовки в [TrackProfileView]. Пустой список — currentRealM вне
     * калибровки (toRaw не нашёл его) или на линии меньше 2 узлов в итоговом окне (самое начало/
     * конец маршрута).
     */
    fun previewPath(
        currentRealM: Double,
        lookbehindM: Double,
        lookaheadM: Double,
        forward: Boolean,
        curveSeverityAt: (Double) -> Double
    ): List<PreviewPoint> {
        val rawStart = toRaw(currentRealM) ?: return emptyList()
        val startIdx = lowerIndexAtLeast(rawStart)
        val step = if (forward) 1 else -1

        val ahead = mutableListOf<Node>()
        run {
            var i = startIdx
            val limitRaw = nodes[startIdx].rawChainageM + step * lookaheadM
            while (i in nodes.indices && (if (forward) nodes[i].rawChainageM <= limitRaw else nodes[i].rawChainageM >= limitRaw)) {
                ahead.add(nodes[i])
                i += step
            }
        }
        val behind = mutableListOf<Node>()
        run {
            var i = startIdx - step
            val limitRaw = nodes[startIdx].rawChainageM - step * lookbehindM
            while (i in nodes.indices && (if (forward) nodes[i].rawChainageM >= limitRaw else nodes[i].rawChainageM <= limitRaw)) {
                behind.add(nodes[i])
                i -= step
            }
        }
        behind.reverse()
        val collected = behind + ahead
        if (collected.size < 2 || ahead.size < 2) return emptyList()

        val originXY = toXY(ahead[0].lat, ahead[0].lon)
        val nextXY = toXY(ahead[1].lat, ahead[1].lon)
        val headingX = nextXY.first - originXY.first
        val headingY = nextXY.second - originXY.second
        val headingLen = sqrt(headingX * headingX + headingY * headingY)
        if (headingLen == 0.0) return emptyList()
        val hx = headingX / headingLen
        val hy = headingY / headingLen

        return collected.map { node ->
            val xy = toXY(node.lat, node.lon)
            val dx = xy.first - originXY.first
            val dy = xy.second - originXY.second
            val localX = dx * hy - dy * hx
            val localY = dx * hx + dy * hy
            PreviewPoint(localX, localY, curveSeverityAt(toReal(node.rawChainageM)))
        }
    }

    /** Обратное к [toReal] (см. doc-комментарий там же) — сырой пикетаж, соответствующий
     *  настоящему [real]. Калибровка должна быть монотонна по ОБОИМ координатам (это уже
     *  обязательное условие для самого [toReal]/[init] — опорные точки иначе были бы неправильно
     *  отсортированы), поэтому тот же бинарный поиск, только по [Pair.second] вместо
     *  [Pair.first]. Null, если real за пределами диапазона покрытия (единственный вызывающий —
     *  [previewPath] — зовёт только с уже известной настоящей позицией головы поезда, которая
     *  физически не может быть за пределами маршрута, но на всякий случай не экстраполируем). */
    private fun toRaw(real: Double): Double? {
        if (real < calibration.first().second || real > calibration.last().second) return null
        var lo = 0
        var hi = calibration.size - 1
        while (lo < hi - 1) {
            val mid = (lo + hi) / 2
            if (calibration[mid].second <= real) lo = mid else hi = mid
        }
        val a = calibration[lo]
        val b = calibration[hi]
        if (b.second == a.second) return a.first
        val t = (real - a.second) / (b.second - a.second)
        return a.first + (b.first - a.first) * t
    }

    /**
     * Проецирует точку [lat]/[lon] на ближайший отрезок пути и возвращает настоящий пикетаж
     * (в метрах РЖД) этой проекции — ЖИВОЕ слежение за GPS (см. MainActivity.startLocationUpdates).
     *
     * Машинист сравнил с "Блокнотом машиниста" (ru.badlog.trainnote) — там поиск совпадения
     * всегда идёт в небольшом окне вокруг ТЕКУЩЕГО места поезда (видно по их же PicketManager/
     * setNearestPoints/moveToCurrentPosition — пикеты рядом с поездом, а не вся линия сразу), а у
     * нас раньше каждый фикс искал ближайшую проекцию ПО ВСЕЙ линии заново ("то скачет то назад,
     * то вперёд, то назад на 2 пикета"). На обычном перегоне это не страшно (ближайший отрезок
     * почти всегда и есть правильный), но там, где физически рядом проходит несколько путей
     * (станции, разъезды, средний путь Тургутуй — Яблоновая и т.п.), два РАЗНЫХ места на линии
     * могут оказаться почти одинаково близко к одной точке GPS — проекция "перескакивала" на
     * формально чуть более близкий, но не тот участок.
     *
     * Теперь, начиная со второго вызова, ищем не по всей линии, а в окне ±[SEARCH_WINDOW_M]
     * вокруг [lastRawChainageM] (см. [windowedRange]) — узкое окно вокруг места, где поезд
     * реально был секунду назад, физически не может содержать сразу оба "похожих" места в
     * разных концах маршрута. Первый вызов на свежем экземпляре (lastRawChainageM ещё null) и
     * любой случай, когда окно почему-то пустым (слишком долгий перерыв GPS) — ищут по всей
     * линии, как раньше (безопасный запасной путь, чтобы не "застрять").
     */
    fun chainageMetersFor(lat: Double, lon: Double): Double {
        val p = toXY(lat, lon)
        val raw = projectOntoRange(p, windowedRange() ?: fullRange)
        lastRawChainageM = raw
        return toReal(raw)
    }

    /** Сырой (некалиброванный, от начала [rawPoints]) пикетаж ближайшей проекции точки на линию
     *  — ВСЕГДА по всей линии целиком, без окна и без обновления [lastRawChainageM]. Только для
     *  разовых вычислений, не связанных с живым слежением за GPS (см. [init] — калибровочные
     *  опорные точки разбросаны по всему маршруту, их не сузить до окна вокруг чего-либо). */
    private fun rawChainageFor(lat: Double, lon: Double): Double = projectOntoRange(toXY(lat, lon), fullRange)

    private val fullRange: IntRange get() = 0 until nodes.size - 1

    private fun projectOntoRange(p: Pair<Double, Double>, range: IntRange): Double {
        var best = nodes[range.first].rawChainageM
        var bestDistSq = Double.MAX_VALUE

        for (i in range) {
            val a = nodes[i]
            val b = nodes[i + 1]
            val ax = toXY(a.lat, a.lon)
            val bx = toXY(b.lat, b.lon)

            val dx = bx.first - ax.first
            val dy = bx.second - ax.second
            val lenSq = dx * dx + dy * dy

            val t = if (lenSq > 0.0) {
                (((p.first - ax.first) * dx + (p.second - ax.second) * dy) / lenSq)
                    .coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            val projX = ax.first + t * dx
            val projY = ax.second + t * dy
            val ddx = p.first - projX
            val ddy = p.second - projY
            val distSq = ddx * ddx + ddy * ddy

            if (distSq < bestDistSq) {
                bestDistSq = distSq
                best = a.rawChainageM + t * (b.rawChainageM - a.rawChainageM)
            }
        }
        return best
    }

    /** Диапазон индексов [nodes], чей сырой пикетаж попадает в ±[SEARCH_WINDOW_M] вокруг
     *  [lastRawChainageM] — null, если ещё нет прошлой позиции (первый вызов) или окно вышло
     *  пустым (см. doc-комментарий у [chainageMetersFor]). [nodes] монотонно растёт по
     *  rawChainageM (строится накоплением расстояния по порядку точек в [init]), поэтому обе
     *  границы находятся обычным бинарным поиском. */
    private fun windowedRange(): IntRange? {
        val last = lastRawChainageM ?: return null
        val loBound = last - SEARCH_WINDOW_M
        val hiBound = last + SEARCH_WINDOW_M
        val lo = lowerIndexAtLeast(loBound)
        val hi = upperIndexAtMost(hiBound)
        return if (lo >= hi) null else lo until hi
    }

    /** Наименьший индекс i, для которого nodes[i].rawChainageM >= [value] (0, если таких нет —
     *  т.е. все узлы уже впереди значения). */
    private fun lowerIndexAtLeast(value: Double): Int {
        var lo = 0
        var hi = nodes.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (nodes[mid].rawChainageM < value) lo = mid + 1 else hi = mid
        }
        return lo.coerceIn(0, nodes.size - 2)
    }

    /** Наибольший индекс отрезка (0 until nodes.size-1), чьё НАЧАЛО всё ещё <= [value]. */
    private fun upperIndexAtMost(value: Double): Int {
        var lo = 0
        var hi = nodes.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (nodes[mid].rawChainageM <= value) lo = mid + 1 else hi = mid
        }
        return lo.coerceIn(1, nodes.size - 1)
    }

    /** Кусочно-линейная интерполяция/экстраполяция сырого пикетажа в настоящий — см.
     *  doc-комментарий класса. За пределами первой/последней опорной точки — линейная
     *  экстраполяция по наклону крайнего отрезка (лучше, чем обрыв: такие точки по курсу
     *  обычно рядом с самым первым/последним якорем, не за десятки км от него). */
    private fun toReal(raw: Double): Double {
        val (r0, v0, r1, v1) = when {
            raw <= calibration.first().first -> {
                val a = calibration[0]
                val b = calibration[1]
                Quad(a.first, a.second, b.first, b.second)
            }
            raw >= calibration.last().first -> {
                val a = calibration[calibration.size - 2]
                val b = calibration[calibration.size - 1]
                Quad(a.first, a.second, b.first, b.second)
            }
            else -> {
                var lo = 0
                var hi = calibration.size - 1
                while (lo < hi - 1) {
                    val mid = (lo + hi) / 2
                    if (calibration[mid].first <= raw) lo = mid else hi = mid
                }
                val a = calibration[lo]
                val b = calibration[hi]
                Quad(a.first, a.second, b.first, b.second)
            }
        }
        if (r1 == r0) return v0
        val t = (raw - r0) / (r1 - r0)
        return v0 + (v1 - v0) * t
    }

    private data class Quad(val r0: Double, val v0: Double, val r1: Double, val v1: Double)

    private fun toXY(lat: Double, lon: Double): Pair<Double, Double> {
        val x = (lon - refLon) * metersPerDegLon
        val y = (lat - refLat) * metersPerDegLat
        return x to y
    }

    private fun distance(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val dx = b.first - a.first
        val dy = b.second - a.second
        return sqrt(dx * dx + dy * dy)
    }

    companion object {
        /** Имя файла в assets/ с точками главного маршрута Хилок — Чернышевск-Забайкальский
         *  (через Читу/Карымскую). */
        const val MAIN_ROUTE_ASSET = "route_main.json"

        /** Имя файла в assets/ с опорными точками калибровки главного маршрута (см.
         *  doc-комментарий класса) — [RouteAnchorAssetLoader]. */
        const val MAIN_ANCHORS_ASSET = "route_main_anchors.json"

        /** Полуширина окна поиска (см. doc-комментарий у [chainageMetersFor]) — с большим
         *  запасом перекрывает любой реалистичный разрыв между ДВУМЯ ПРИНЯТЫМИ GPS-фиксами
         *  (MainActivity уже отбрасывает совсем плохие/неправдоподобные фиксы отдельно, см.
         *  isPlausibleGpsFix) — пока эти фиксы продолжают приходить, поезд физически не может
         *  уйти на 5км от прошлой подтверждённой позиции за секунды между ними. */
        private const val SEARCH_WINDOW_M = 5000.0
    }
}
