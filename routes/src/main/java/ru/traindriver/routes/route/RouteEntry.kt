package ru.traindriver.routes.route

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Один счётчик электроэнергии (тяга или рекуперация) — показания "принято"/"сдано" (ТЗ —
 *  образец из маршрутного листа, строки '"тяга" 1-4 сек'/'"рекуп" 1-4 сек'). */
data class EnergyMeter(val prinyato: String = "", val sdano: String = "") {
    /** Сдано минус принято; null, пока не заполнены оба показания. */
    val difference: Long?
        get() {
            val from = prinyato.toLongOrNull() ?: return null
            return (sdano.toLongOrNull() ?: return null) - from
        }

    /** Счётчик назад не крутится: сдано меньше принятого — ошибка ввода. */
    val isWrong: Boolean get() = (difference ?: 0) < 0
}

/** Проверка и подсчёт счётчиков. [divisor] — сколько единиц счётчика в одной целой: 100, если
 *  последние две цифры показания — сотые доли, иначе 10 (столбец "десятичн." таблицы). */
object EnergyCheck {
    /** Пояснение к счётчику тяги или рекуперации; "" — сказать нечего.
     *  Тяга за поездку обязана накрутить, рекуперацию могли не применять. */
    fun note(meter: EnergyMeter, traction: Boolean, divisor: Double = 100.0): String {
        val difference = meter.difference ?: return ""
        return when {
            difference < 0 -> "ошибка: сдано меньше принятого"
            difference == 0L -> if (traction) "не крутит — счётчик неисправен" else "рекуперации не было"
            else -> (if (traction) "сожгли " else "вернули ") + EnergyNorm.number(difference / divisor)
        }
    }

    /** null, пока есть ошибочный счётчик или не заполнен ни один. */
    fun total(traction: List<EnergyMeter>, regen: List<EnergyMeter>, divisor: Double = 100.0): String? {
        val all = traction + regen
        if (all.any { it.isWrong } || all.all { it.difference == null }) return null
        val burned = traction.sumOf { it.difference ?: 0 } / divisor
        val returned = regen.sumOf { it.difference ?: 0 } / divisor
        return "тяга ${EnergyNorm.number(burned)} − рекуперация ${EnergyNorm.number(returned)} = ${EnergyNorm.number(burned - returned)}"
    }
}

/** Одно следование пассажиром; за поездку их может быть несколько. */
data class PassengerTrip(
    val routeNumber: String = "",
    val yavka: String = "",
    val sdacha: String = "",
    val vehicle: String = RouteEntry.VEHICLE_TRAIN,
    val trainNumber: String = "",
    val departure: String = "",
    val arrival: String = "",
    val from: String = "",
    val to: String = ""
) {
    fun minutes(): Int? = WorkTime.between(yavka, sdacha)

    fun isEmpty(): Boolean = this == PassengerTrip(vehicle = vehicle)
}

/** Одно ограничение скорости: станция или километр и скорость. */
data class SpeedRestriction(val place: String = "", val speed: String = "")

/** Одна остановка в пути следования — станция/км + время прибытия/отправления (ТЗ — образец
 *  из маршрутного листа, строки "станция или км"/приб/отпр/простой; простой считается сам —
 *  отправление минус прибытие, см. [idleMinutes]). [warning] — предупреждение, полученное на
 *  этой остановке. */
data class Stop(
    val place: String = "",
    val arrival: String = "",
    val departure: String = "",
    val warning: String = "",
    /** Принимали на боковой путь (столбец "бок."). */
    val sideTrack: Boolean = false,
    /** Столбец "Примечания": по какому пути ехали или стояли, кто ДСП и т.п. */
    val note: String = "",
    /** "Вне маршрута" — фактическое время; в распечатку идёт, только если машинист это отметил. */
    val offRouteArrival: String = "",
    val offRouteDeparture: String = "",
    val printOffRoute: Boolean = false,
    /** Комментарий машиниста; в распечатку и таблицу идёт, только если машинист это отметил. */
    val comment: String = "",
    val printComment: Boolean = false
) {
    /** Остановка с тем временем, которое нужно в распечатке. */
    fun printed(): Stop = if (!printOffRoute) this else copy(arrival = offRouteArrival.ifBlank { arrival }, departure = offRouteDeparture.ifBlank { departure })

    val printedComment: String get() = if (printComment) comment.trim() else ""

    /** Стоянка; null, если нет прибытия или отправления (первая и последняя станции). */
    fun idleMinutes(): Int? = WorkTime.between(arrival, departure)
}

/** Документ в расшифровку — ВУ-45, ДУ-61, рапорт или произвольный: когда и где выдан.
 *  [text] — комментарий. [trainNumber], [weight], [axles] заполнены, только если в документе не то,
 *  что в разделе 1. [files] — имена вложенных снимков и файлов, см. DocumentFiles. */
data class IssuedDocument(
    val dateMillis: Long, val time: String = "", val station: String = "", val text: String = "",
    val trainNumber: String = "", val weight: String = "", val axles: String = "", val files: List<String> = emptyList()
)

/** Один полурейс манёвров: "114 путь → за М146". [kind] — за сигнал, до сигнала или на путь. */
data class ManeuverMove(val from: String = "", val kind: String = KINDS.first(), val to: String = "") {
    fun isBlank(): Boolean = from.isBlank() && to.isBlank()

    companion object {
        val KINDS = listOf("за", "до", "на")
    }
}

/** Маневровая работа на одной станции; за поездку их может быть несколько. */
data class Maneuver(val start: String = "", val end: String = "", val station: String = "", val moves: List<ManeuverMove> = emptyList()) {
    fun minutes(): Int? = WorkTime.between(start, end)

    /** Полурейсы подряд — один маршрут: "М273 → М275 → М137 → НМБ". Новый маршрут начинается,
     *  только если полурейс начат не там, где закончился предыдущий. */
    fun routes(): List<String> {
        val routes = mutableListOf<MutableList<String>>()
        for (move in moves.filter { !it.isBlank() }) {
            val from = move.from.trim()
            val points = routes.lastOrNull()?.takeIf { from.isEmpty() || from == it.last() }
                ?: mutableListOf<String>().also { routes.add(it) }
            for (point in listOf(from, move.to.trim())) if (point.isNotEmpty() && point != points.lastOrNull()) points.add(point)
        }
        return routes.map { it.joinToString(ARROW) }
    }

    companion object {
        const val ARROW = " → "
    }
}

/** Автоведение на одном маршруте: сколько всего проехали и сколько из них в автоведении, км. */
data class AutopilotTrip(val totalKm: String = "", val autopilotKm: String = "") {
    fun isWrong(): Boolean = (autopilotKm.toIntOrNull() ?: 0) > (totalKm.toIntOrNull() ?: 0)

    fun percent(): Int? = percent(listOf(this))

    companion object {
        /** Общий процент — от суммы километров, а не среднее из процентов. */
        fun percent(trips: List<AutopilotTrip>): Int? {
            if (trips.any { it.isWrong() }) return null
            val total = trips.sumOf { it.totalKm.toIntOrNull() ?: 0 }
            if (total == 0) return null
            return Math.round(trips.sumOf { it.autopilotKm.toIntOrNull() ?: 0 } * 100.0 / total).toInt()
        }
    }
}

/** Один локомотив внутри участка следования сплоткой/толкачом/двойной тягой ([TractionLeg]) —
 *  машинист: "указываем электровоз, плюс добавить локомотив... могут там локомотивы
 *  поменяться" — список локомотивов на одном и том же участке/виде следования. */
data class TractionLocomotive(val series: String = "", val number: String = "")

/** Один участок следования сплоткой/толкачом/двойной тягой — от/до + вид + список
 *  локомотивов на этом участке. Машинист: "от одной станции ехали одним видом до другой,
 *  потом другим видом... добавляем локомотивы, и плюс можно ещё добавить вид следования" —
 *  то есть ДВА независимых списка: участки (этот класс, кнопка "+ вид следования") и внутри
 *  каждого участка — локомотивы (кнопка "+ локомотив"). */
data class TractionLeg(
    val kind: String = KIND_SPLOTKA,
    val from: String = "",
    val to: String = "",
    val locomotives: List<TractionLocomotive> = emptyList()
) {
    companion object {
        const val KIND_SPLOTKA = "Сплотка"
        const val KIND_PERESYLKA = "Пересылка"
        const val KIND_TOLKACH = "Толкач"
        const val KIND_PUSH = "Подталкивание"
        const val KIND_DOUBLE = "Двойная тяга"
        val KINDS = listOf(KIND_DOUBLE, KIND_TOLKACH, KIND_PUSH, KIND_SPLOTKA, KIND_PERESYLKA)
    }
}

/** Одна проба тормозов — машинист: "можно сначала одну делаем пробу тормозов, потом плюсиком,
 *  если еще надо сделать одну, вторую, третью" — список, не фиксированное число полей; место —
 *  километр + пикет (не время, машинист поправил), и скорость, на которой сделана проба. */
data class BrakeTest(val km: String = "", val pk: String = "", val speed: String = "")

/** Один приказ — машинист поправил: примечание (кто дал приказ) относится к КАЖДОМУ приказу
 *  отдельно, не общий список: "ввожу номер, на что дан приказ и кто его дал, там могут быть
 *  2-3 человека, подтверждающие. Потом следующий приказ — там уже дают другие." —
 *  [confirmers] — свой список имён на этот приказ, кнопкой "+". */
data class OrderItem(val number: String = "", val subject: String = "", val confirmers: List<String> = emptyList())

/** Одна строка "Требуемое нажатие" справки ВУ-45. [marked] — строка,
 *  которую таблица выделяет цветом. */
data class RequiredForce(val coefficient: Double, val force: Double, val marked: Boolean)

/** Один пункт в "Нажатие колодок" — достижимое нажатие по категории вагонов (справка ВУ-45).
 *  [coefficient] и [label] — из фиксированного списка категорий настоящего маршрутного листа
 *  (см. doc-комментарий у BrakeShoeCategories), [axles] — машинист вводит сам. Произвольная
 *  категория (не из списка) — [label] пустой, коэффициент вводится тоже вручную в [coefficient]
 *  как текст. */
data class BrakeShoeRow(val label: String = "", val coefficient: String = "", val axles: String = "") {
    fun coefficientValue(): Double? = coefficient.replace(',', '.').toDoubleOrNull()
}

/** Фиксированные категории вагонов и их "нажатие на ось" — из настоящего маршрутного листа
 *  машиниста (справка ВУ-45, столбцы S/W, строки 18-24). Машинист вводит только число осей
 *  каждой категории — нажатие колодок и число вагонов считаются сами ([RouteEntry.brakeShoeCalc]). */
object BrakeShoeCategories {
    val DEFAULT: List<BrakeShoeRow> = listOf(
        BrakeShoeRow(label = "Порожние и гружёные 24 т и менее", coefficient = "3.5"),
        BrakeShoeRow(label = "Порожние цистерны с тарой 27 т и выше", coefficient = "4.5"),
        BrakeShoeRow(label = "Гружёные 25–70 т", coefficient = "7"),
        BrakeShoeRow(label = "Потележечное торможение", coefficient = "7.5"),
        BrakeShoeRow(label = "Гружёные свыше 70 т", coefficient = "8.5"),
        BrakeShoeRow(label = "Холодные эл-зы", coefficient = "9.8"),
        BrakeShoeRow(label = "Горячие эл-зы", coefficient = "14")
    )
}

/**
 * Одна запись маршрутного листа — по образцу таблицы, которую прислал машинист. Заполняется
 * по разделам, у каждого свой экран (кнопки на RouteEntryActivity), а черновик на всех один —
 * RouteDraftStore: 1 общие данные, 2 электроэнергия, 3 следование пассажиром, 4 информация о
 * следовании, 5 приказы, 6 двойная тяга и толкач, 7 маневровая работа, 8 справка ВУ-45,
 * 9 документы в расшифровку, 10 ограничения скорости, 11 пробы тормозов, 12 расчёт,
 * 13 распечатка, 14 данные для ЭММ.
 *
 * Время хранится строкой "ЧЧ:ММ" (или "", если машинист это поле ещё не заполнил).
 */
data class RouteEntry(
    val id: Long,
    val dateMillis: Long,
    // Приёмка
    val routeNumber: String = "",
    val yavka: String = "",
    val priemkaStart: String = "",
    val priemkaEnd: String = "",
    val sdachaPrevCrew: String = "",
    val kpVyhod: String = "",
    val locoNumber: String = "",
    val locoSeries: String = "",
    val bruttoT: String = "",
    val nettoT: String = "",
    val axles: String = "",
    val condLength: String = "",
    /** Температура участка — нужна в зимний период (машинист: "начинается... заканчивается
     *  1 марта"), вводится вручную, не с интернета. Знак машинист пишет сам ("-30" и т.п.). */
    val temperatureC: String = "",
    val depotAssignment: String = "",
    val trainNumber: String = "",
    val safetyDeviceType: String = "",
    val safetyDeviceNumber: String = "",
    val cassetteNumber: String = "",
    val usavpNumber: String = "",
    val cardNumber: String = "",
    val assistantDriver: String = "",
    val assistantBadge: String = "",
    val handoverRole: String = "",
    val handoverName: String = "",
    /** Кому сдан локомотив (строка "Принял") и передана ли ему справка ВУ-45: это отдельная
     *  отметка — принять могут и без передачи справки. */
    val receiverRole: String = "",
    val receiverName: String = "",
    val certificatePassed: Boolean = false,
    /** Поездка окончена в основном депо: отмечено вручную; null — программа решает по станции прибытия. */
    val atHome: Boolean? = null,
    // Электроэнергия
    val tractionMeters: List<EnergyMeter> = List(MIN_METERS) { EnergyMeter() },
    val regenMeters: List<EnergyMeter> = List(MIN_METERS) { EnergyMeter() },
    val tractionMetersOk: Boolean = true,
    val regenMetersOk: Boolean = true,
    /** Последние две цифры счётчиков — сотые доли; иначе последняя цифра — десятые. */
    val metersInHundredths: Boolean = true,
    // В пути следования
    /** Откуда и куда: станция или километр, записанный числом. */
    val fromStation: String = "",
    val toStation: String = "",
    val direction: Direction = Direction.EVEN,
    /** Ветка после Карымской, выбранная вручную: нужна, когда вместо станций указаны километры. */
    val branch: String = "",
    val stops: List<Stop> = emptyList(),
    val speedRestrictions: List<SpeedRestriction> = emptyList(),
    val maneuvers: List<Maneuver> = emptyList(),
    val kpZahod: String = "",
    val sdachaStart: String = "",
    val sdachaEnd: String = "",
    val sdachaFinal: String = "",
    // Следование пассажиром
    val passengerTrips: List<PassengerTrip> = emptyList(),
    // Справка
    val tractionLegs: List<TractionLeg> = emptyList(),
    val orders: List<OrderItem> = emptyList(),
    /** Примечания к поездке — в таблице они идут вместе с приказами. */
    val notes: String = "",
    val brakeShoeRows: List<BrakeShoeRow> = BrakeShoeCategories.DEFAULT,
    val densityFact2: String = "",
    val densityFact4: String = "",
    /** Изменения состава в пути, по порядку следования. */
    val trainChanges: List<TrainChange> = emptyList(),
    val extraCertificates: List<ExtraCertificate> = emptyList(),
    /** На какой состав справку передали, если их несколько; null — на последний, см. [passedCertificate]. */
    val passedTrain: Int? = null,
    /** Едут через перевал: в распечатку идёт и расчёт ТБ на горный участок. */
    val mountainBrakeCalc: Boolean = false,
    val brakeTests: List<BrakeTest> = emptyList(),
    /** Процент, вписанный руками в прежних версиях; теперь он считается по [autopilotTrips]. */
    val autopilotPercent: String = "",
    val autopilotTrips: List<AutopilotTrip> = emptyList(),
    /** Документы в расшифровку: справки ВУ-45, предупреждения ДУ-61, рапорты и произвольные. */
    val brakeCertificates: List<IssuedDocument> = emptyList(),
    val warningForms: List<IssuedDocument> = emptyList(),
    val reports: List<IssuedDocument> = emptyList(),
    val otherDocuments: List<IssuedDocument> = emptyList(),
    /** Общее примечание из прежних версий; теперь текст пишется в самом документе. */
    val dokDecoding: String = ""
) {
    companion object {
        /** На электровозе обычно три секции; лишние счётчики добавляются. */
        const val MIN_METERS = 3
        const val VEHICLE_TRAIN = "Поезд"
        const val VEHICLE_CAR = "Авто (УАЗ)"
        private const val MAX_TRIP_MINUTES = 18 * 60
        const val ROLE_WARMER = "прогр."
    }

    /** Длина поезда в метрах, из усл.длины и серии эл-за — машинист: "чтобы длина, что
     *  просчитывалась в метрах" — см. LocomotiveTable.lengthMeters(). */
    fun lengthMeters(): Double? {
        val condLengthValue = condLength.toDoubleOrNull() ?: return null
        return LocomotiveTable.lengthMeters(locoSeries, condLengthValue)
    }

    /** Рабочее время поездки: явка — сдача окончательная. */
    fun workMinutes(): Int? = WorkTime.between(yavka, sdachaFinal)

    /** Время следования пассажиром: своя явка — своя сдача. В [workMinutes] не входит. */
    fun passengerMinutes(): Int? = passengerTrips.mapNotNull { it.minutes() }.takeIf { it.isNotEmpty() }?.sum()

    val meterDivisor: Double get() = if (metersInHundredths) 100.0 else 10.0

    fun startKm(): Int? = LineStations.kmOf(fromStation)

    fun endKm(): Int? = LineStations.kmOf(toStation)

    fun isEven(): Boolean? {
        val from = startKm() ?: return null
        val to = endKm() ?: return null
        return if (from == to) null else to > from
    }

    /** Ветка по станциям "откуда" и "куда"; если там километр — выбранная машинистом, а если он
     *  не выбрал — по станциям остановок. */
    fun lineBranch(): String? = routeBranch() ?: branch.ifBlank { null }
        ?: (stops.map { it.place } + speedRestrictions.map { it.place }).firstNotNullOfOrNull { LineStations.branchOf(it) }

    fun routeBranch(): String? = listOf(fromStation, toStation).firstNotNullOfOrNull { LineStations.branchOf(it) }

    /** Поездка начинается или кончается на километре, который есть на обеих ветках. */
    fun needsBranchChoice(): Boolean = routeBranch() == null && listOf(fromStation, toStation).any { LineStations.needsBranch(it) }

    fun firstDeparture(): String? = stops.firstOrNull { it.departure.isNotBlank() }?.departure

    fun lastArrival(): String? = stops.lastOrNull { it.arrival.isNotBlank() }?.arrival

    fun idleMinutes(): Int = stops.sumOf { it.idleMinutes() ?: 0 }

    fun maneuverMinutes(): Int = maneuvers.sumOf { it.minutes() ?: 0 }

    /** Поезда, для которых норма считается "резервом". */
    fun isReserveForNorm(): Boolean = trainNumber.toIntOrNull()?.let { it in 4001..4998 || it in 8901..8998 } ?: false

    /** Расчётное число вагонов — машинист: "сколько это в грузовых вагонах, сколько в
     *  пассажирских" — грузовые считаются по осям (оси÷4), пассажирские по длине (длина÷25),
     *  как в настоящем маршрутном листе (формулы E9/F9). */
    fun freightWagonsEstimate(): Double? = axles.toDoubleOrNull()?.div(4.0)

    fun passengerWagonsEstimate(): Double? = lengthMeters()?.div(25.0)

    private fun axleLoad(): Double? {
        val weight = bruttoT.toDoubleOrNull() ?: return null
        return weight / (axles.toDoubleOrNull()?.takeIf { it > 0 } ?: return null)
    }

    /** Требуемые ручные оси: 0,8 % веса на равнине и 1,6 % на перевале (ячейки O23, P23). */
    fun requiredHandAxles(mountain: Boolean): Double? = bruttoT.toDoubleOrNull()?.let { it * (if (mountain) 1.6 else 0.8) / 100 }

    /** Вес для требуемого нажатия: у поезда до 100 осей прибавляется вес локомотива (W17). */
    fun weightForBrakes(): Double? {
        val weight = bruttoT.toDoubleOrNull() ?: return null
        return if ((axles.toIntOrNull() ?: 0) > 100) weight else weight + LocomotiveTable.weightTonnes(locoSeries, locoNumber)
    }

    /** "Требуемое нажатие" справки ВУ-45; выделяются те же строки, что и в таблице: 0,55 и 0,44 —
     *  порожние поезда, 0,33-0,28 — наибольшая ступень, которой хватает фактического нажатия. */
    fun requiredForces(): List<RequiredForce> {
        val weight = weightForBrakes()?.takeIf { axleLoad() != null } ?: return emptyList()
        val trainAxles = axles.toIntOrNull() ?: 0
        val loaded = (nettoT.toDoubleOrNull() ?: 0.0) != 0.0
        val used = brakeShoeRows.filter { (it.axles.toDoubleOrNull() ?: 0.0) > 0 }.map { it.coefficient }.toSet()
        val fact = brakeShoeTotals().totalForce
        val step = listOf(0.33, 0.32, 0.31, 0.3, 0.29, 0.28).firstOrNull { weight * it < fact }
        return listOf(0.55, 0.44, 0.33, 0.32, 0.31, 0.3, 0.29, 0.28).map { k ->
            val marked = when (k) {
                0.55 -> used == setOf("3.5") && !loaded && trainAxles < 350
                0.44 -> trainAxles > 349 || used == setOf("4.5")
                else -> loaded && k == step
            }
            RequiredForce(k, weight * k, marked)
        }
    }

    /** Осей с включёнными тормозами, если их в поезде 350 и больше (ячейка U14). */
    fun brakedAxlesInLongTrain(): Int? {
        val count = axles.toIntOrNull()?.takeIf { it >= 350 } ?: return null
        return count - kotlin.math.ceil((count - 20) / 16.0).toInt() * 4
    }

    /** Расчёт тормозных башмаков для закрепления: при нагрузке меньше 10 т на ось 0,8 % веса (в горах
     *  1,6 %), иначе 0,3 % (0,6 %); результат округляется вверх, как в таблице. */
    fun brakeCalc(mountain: Boolean): String? {
        val weight = bruttoT.toIntOrNull() ?: return null
        val tenths = (if ((axleLoad() ?: return null) < 10) 8 else 3) * (if (mountain) 2 else 1)
        return "$weight Х ${EnergyNorm.number(tenths / 10.0, 1)} ÷ 100 = ${(weight * tenths + 999) / 1000}"
    }

    /** Итог "нажатие колодок" (справка ВУ-45) по категориям вагонов — сумма введённых осей,
     *  сумма нажатия (ось × коэффициент) и сумма вагонов (оси ÷ 4), из настоящего маршрутного
     *  листа (столбцы T/U/V, строки 18-30). [axlesMismatch] — разница с общим числом осей
     *  поезда ("Оси" на "Приёмке"): 0 — сошлось, >0 — не хватает категорий, <0 — лишние. */
    data class BrakeShoeTotals(val totalAxles: Double, val totalForce: Double, val totalWagons: Double, val axlesMismatch: Double?)

    fun brakeShoeTotals(): BrakeShoeTotals {
        var totalAxles = 0.0
        var totalForce = 0.0
        for (row in brakeShoeRows) {
            val a = row.axles.toDoubleOrNull() ?: continue
            val c = row.coefficientValue() ?: continue
            totalAxles += a
            totalForce += a * c
        }
        val trainAxles = axles.toDoubleOrNull()
        return BrakeShoeTotals(totalAxles, totalForce, totalAxles / 4.0, trainAxles?.let { it - totalAxles })
    }

    private fun receiverLabel(): String {
        val who = if (receiverRole == ROLE_WARMER) listOf(ROLE_WARMER, receiverName) else listOf("маш.", receiverRole, receiverName)
        return who.filter { it.isNotBlank() }.joinToString(" ")
    }

    /** Какая система стоит с этим прибором — формула AX4 настоящего маршрутного листа. */
    private fun safetySystem(): String? = when (safetyDeviceType) {
        "" -> null
        "БИЛ-УТ", "БИЛ-В", "БИЛ-У" -> "КЛУБ, САУТ"
        else -> "АЛСН, САУТ"
    }

    private fun routeLabel(): String = "$fromStation - $toStation"

    /** Сводка для распечатки — слово в слово как ячейка AG1 маршрутного листа и только то, что
     *  есть в ней (счётчики, приказы и прочее сюда не входят). Строки, для которых ничего не
     *  введено, пропускаются. Данные машиниста одни на все поездки, см. DriverSettings. */
    fun printoutHeader(driverName: String, driverBadge: String, driverColumn: String): String {
        val lines = mutableListOf<String>()
        fun addParts(vararg parts: String?) {
            val present = parts.filterNotNull()
            if (present.isNotEmpty()) lines.add(present.joinToString("; "))
        }
        fun part(value: String, text: String = value) = text.takeIf { value.isNotBlank() }

        lines.add("Дата ${MoscowTime.format("d.MM.yyyy").format(dateMillis)}  Участок: ${routeLabel()};" + (part(temperatureC, " t=$temperatureC°C") ?: ""))
        addParts(part(locoSeries + locoNumber, "Локомотив: $locoSeries №$locoNumber"), part(depotAssignment, " Депо приписки: $depotAssignment"))
        addParts(
            part(safetyDeviceType + safetyDeviceNumber, "$safetyDeviceType №$safetyDeviceNumber"),
            part(cassetteNumber, "КР/МП №$cassetteNumber"), part(cardNumber, "ЭК К:$cardNumber")
        )
        addParts(safetySystem()?.let { "Приб. безоп.: $it" }, part(usavpNumber, "УСАВП № $usavpNumber"))
        val trains = compositions()
        trains.forEachIndexed { i, train ->
            val data = train.trainData()
            if (data.isNotEmpty()) lines.add((if (i == 0) "Поезд: " else "Изменение состава, ${changePlace(i)}: ") + data)
        }
        val printed = copy(stops = stops.map { it.printed() })
        addParts(printed.firstDeparture()?.let { "Отпр.: ${printTime(it)}" }, printed.lastArrival()?.let { "Приб.: ${printTime(it)}" })
        if (certificatePassed) {
            val passed = passedCertificate()
            lines.add("Справку об обеспечении поезда №${passed.trainNumber} тормозами с фактическим")
            lines.add("нажатием ${trimPrintNum(passed.brakeShoeTotals().totalForce)} передал ${receiverLabel()}")
        }
        trains[0].brakeShoeCalc()?.let { lines.add("Расчет ТБ $it") }
        lines.addAll(brakeCalcAfterChanges())
        val tests = brakeTests.filter { it.km.isNotBlank() }
        if (tests.isNotEmpty()) lines.add("П/торм. " + tests.joinToString(", ") { "${it.km} км ${it.pk} пк V=${it.speed}" } + ";")
        if (assistantDriver.isNotBlank()) lines.add("ТЧПМ $assistantDriver" + (part(assistantBadge, "  таб. №$assistantBadge") ?: ""))
        lines.add("ТЧМ $driverName; таб. №$driverBadge; колонна №$driverColumn; подпись _______")
        return lines.joinToString("\n")
    }

    private fun brakeShoeCalc(): String? = brakeCalc(mountain = false)?.let { if (mountainBrakeCalc) "$it; ${brakeCalc(mountain = true)}" else it }

    /** Состав в пути менялся — на каждый новый поезд помощник пишет свой расчёт. Если вес и оси
     *  остались прежними (сменился только номер), второй раз тот же расчёт не пишется. */
    fun brakeCalcAfterChanges(): List<String> = compositions().map { it.brakeShoeCalc() }.zipWithNext()
        .mapNotNull { (before, calc) -> calc?.takeIf { it != before }?.let { "Расчет ТБ $it" } }

    private fun trainData(): String = listOfNotNull(
        "№$trainNumber".takeIf { trainNumber.isNotBlank() }, "вес нт/бр: ${nettoT.ifBlank { "0" }}/$bruttoT".takeIf { bruttoT.isNotBlank() },
        "осей $axles".takeIf { axles.isNotBlank() }, "усл. дл. $condLength".takeIf { condLength.isNotBlank() }
    ).joinToString("; ")

    private fun changePlace(index: Int): String = trainChanges[index - 1].place.let { if (it.toIntOrNull() != null) "$it км" else "ст. $it" }

    /** Следование для распечатки — как ячейка AG13 маршрутного листа; манёвры стоят на своём
     *  месте среди остановок. */
    fun stopsLog(): String {
        val blocks = stops.map { printStop(it.printed()) }.toMutableList()
        for (m in maneuvers.reversed()) blocks.add(maneuverPosition(m), printManeuver(m))
        return blocks.filter { it.isNotBlank() }.joinToString("\n")
    }

    /** Строки следования для таблицы: каждый маршрут манёвров — своя строка "ман. 114 путь-М146".
     *  Таблица сама меняет на стрелку только первый дефис, поэтому дальше стрелки стоят сразу. */
    fun journeyRows(): List<Stop> {
        val blocks = stops.filter { it.copy(comment = "", printComment = false) != Stop() }.map { listOf(it) }.toMutableList()
        val withStops = copy(stops = blocks.flatten())
        for (m in maneuvers.reversed()) {
            blocks.add(withStops.maneuverPosition(m), m.routes().map { route ->
                Stop(place = m.station, note = "ман. " + route.replaceFirst(Maneuver.ARROW, "-"))
            })
        }
        return blocks.flatten()
    }

    private fun printStop(stop: Stop): String {
        val place = stop.place.trim()
        val note = stop.note.trim()
        if (place.isEmpty() && note.isEmpty()) return ""
        val times = listOf(stop.arrival, stop.departure).filter { it.isNotBlank() }.joinToString(" - ") { printTime(it) } +
            (stop.idleMinutes()?.let { " (${WorkTime.format(it)})" } ?: "")
        fun text(separator: String, vararg parts: String) = parts.filter { it.isNotBlank() }.joinToString(separator)
        return when {
            place.toIntOrNull() != null -> text("\n", text(" ", "$place км", note, times), stop.printedComment)
            LineStations.isEntrySignal(place) -> text("\n", place, times, note, stop.printedComment)
            else -> text("\n", text(" ", "ст. $place", note), times, stop.printedComment)
        }
    }

    private fun printManeuver(m: Maneuver): String =
        (listOf("ман. раб." + if (m.station.isBlank()) "" else " ст. ${m.station}") + m.routes()).joinToString("\n")

    /** Перед какой остановкой записать манёвры: по времени начала, а без него — сразу после
     *  последней стоянки на той же станции. */
    internal fun maneuverPosition(m: Maneuver): Int {
        val origin = stops.firstNotNullOfOrNull { it.arrival.ifBlank { it.departure }.ifBlank { null } }
        val start = origin?.let { offset(it, m.start) }
        val previous = if (start != null) {
            stops.indexOfLast { stop -> offset(origin, stop.arrival.ifBlank { stop.departure })?.let { it <= start } ?: false }
        } else {
            stops.indexOfLast { it.place == m.station }.takeIf { it >= 0 } ?: stops.lastIndex
        }
        return previous + 1
    }

    /** Минуты от начала следования; манёвры до отправления получаются с минусом. */
    private fun offset(origin: String, time: String): Int? =
        WorkTime.between(origin, time)?.let { if (it > MAX_TRIP_MINUTES) it - 24 * 60 else it }

    /** В маршрутном листе часы без нуля впереди: "4:25". */
    private fun printTime(time: String): String = if (time.length > 4) time.removePrefix("0") else time

    private fun trimPrintNum(value: Double): String {
        val rounded = Math.round(value * 100) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString()
    }

    val documents: List<IssuedDocument> get() = brakeCertificates + warningForms + reports + otherDocuments

    /** Поездка, загруженная из Excel вместо [old]: снимков в таблице нет, поэтому документы со
     *  снимками остаются прежними. */
    fun keepingFilesOf(old: RouteEntry): RouteEntry {
        val day = MoscowTime.format("yyyyMMdd")
        fun key(d: IssuedDocument) = "${day.format(d.dateMillis)} ${d.time} ${d.station}"
        fun merge(new: List<IssuedDocument>, before: List<IssuedDocument>): List<IssuedDocument> {
            val left = before.filter { it.files.isNotEmpty() }.toMutableList()
            return new.map { d -> left.firstOrNull { key(it) == key(d) }?.also { left.remove(it) } ?: d } + left
        }
        // Осей справки на изменённый состав в таблице нет, только итог.
        val changes = trainChanges.mapIndexed { i, change ->
            val same = old.trainChanges.getOrNull(i)?.takeIf { change.brakeShoeRows == null && it.place == change.place && old.compositions()[i + 1].axles == compositions()[i + 1].axles }
            if (same == null) change else change.copy(brakeShoeRows = same.brakeShoeRows, densityFact2 = same.densityFact2, densityFact4 = same.densityFact4)
        }
        // В таблице только комментарии для распечатки. Остальные остаются у той же станции или у того же времени.
        val commented = old.stops.filter { it.comment.isNotBlank() }.toMutableList()
        fun commented(stop: Stop): Stop {
            val same = commented.firstOrNull { it.place.trim() == stop.place.trim() && it.arrival == stop.arrival && it.departure == stop.departure }
                ?: commented.firstOrNull { LineStations.isSame(it.place, stop.place) }
                ?: commented.firstOrNull { it.arrival.isNotBlank() && it.arrival == stop.arrival || it.departure.isNotBlank() && it.departure == stop.departure }
            same?.let { commented.remove(it) }
            return if (same == null || stop.comment.isNotBlank()) stop else stop.copy(comment = same.comment)
        }
        return copy(
            stops = stops.map { commented(it) },
            // Второй справки и того, какую передали, в таблице нет.
            extraCertificates = old.extraCertificates, passedTrain = old.passedTrain,
            trainChanges = changes, brakeCertificates = merge(brakeCertificates, old.brakeCertificates), warningForms = merge(warningForms, old.warningForms),
            reports = merge(reports, old.reports), otherDocuments = merge(otherDocuments, old.otherDocuments)
        )
    }

    /** Короткая строка для строки списка в RoutesActivity. */
    fun summary(): String {
        val ride = passengerTrips.firstOrNull()
        if (ride != null && listOf(fromStation, toStation).all { it.isBlank() })
            return "пассажиром ${ride.from.ifBlank { "?" }} → ${passengerTrips.last().to.ifBlank { "?" }}"
        val route = "${LineStations.label(fromStation).ifBlank { "?" }} → ${LineStations.label(toStation).ifBlank { "?" }}"
        return route + when (isEven()) {
            true -> " (чёт)"
            false -> " (нечёт)"
            null -> ""
        }
    }
}

/** Хранилище записей маршрута — приватный JSON-файл в filesDir приложения. Читают и пишут по очереди: чтение
 *  посреди записи из другого потока удалило бы недописанный файл, и запись пропала бы. */
object RoutesStore {
    private const val FILE_NAME = "routes.json"

    private fun file(context: Context) = AtomicFile(File(context.filesDir, FILE_NAME))

    @Synchronized
    fun loadAll(context: Context): List<RouteEntry> {
        val f = file(context)
        if (!f.baseFile.exists()) return emptyList()
        loaded?.let { (stamp, list) -> if (stamp == stampOf(f)) return list }
        val array = JSONArray(f.readFully().toString(Charsets.UTF_8))
        return buildList(array.length()) {
            for (i in 0 until array.length()) add(fromJson(array.getJSONObject(i)))
        }.sortedByDescending { it.dateMillis }.also { loaded = stampOf(f) to it }
    }

    /** Прочитанный список: поездок бывает на несколько лет, и разбирать файл каждый раз долго.
     *  Годится, пока файл на диске тот же. */
    private var loaded: Pair<List<Any>, List<RouteEntry>>? = null

    private fun stampOf(f: AtomicFile): List<Any> = f.baseFile.let { listOf(it.path, it.lastModified(), it.length()) }

    fun find(context: Context, id: Long): RouteEntry? = loadAll(context).find { it.id == id }

    @Synchronized
    fun save(context: Context, entry: RouteEntry) {
        val all = loadAll(context).toMutableList()
        val idx = all.indexOfFirst { it.id == entry.id }
        if (idx >= 0) all[idx] = entry else all.add(entry)
        writeAll(context, all)
    }

    /** Несколько поездок сразу, одной записью на диск. */
    @Synchronized
    fun saveAll(context: Context, entries: List<RouteEntry>) {
        val ids = entries.map { it.id }.toSet()
        writeAll(context, loadAll(context).filterNot { it.id in ids } + entries)
    }

    @Synchronized
    fun delete(context: Context, id: Long) {
        writeAll(context, loadAll(context).filterNot { it.id == id })
    }

    /** Удалённая поездка: [at] — когда удалили. */
    class Deleted(val route: RouteEntry, val at: Long)

    const val TRASH_DAYS = 30
    private const val TRASH_MS = TRASH_DAYS * 24 * 3_600_000L

    private fun trashFile(context: Context) = AtomicFile(File(context.filesDir, "deleted.json"))

    /** Корзина, сверху удалённые последними. Поездки, которая снова есть в списке (вернули, загрузили из Excel), в ней нет. */
    @Synchronized
    fun trash(context: Context, now: Long = System.currentTimeMillis()): List<Deleted> {
        val f = trashFile(context)
        if (!f.baseFile.exists()) return emptyList()
        val array = try { JSONArray(f.readFully().toString(Charsets.UTF_8)) } catch (e: JSONException) { return emptyList() }
        val present = loadAll(context).map { it.id }.toSet()
        return List(array.length()) { array.getJSONObject(it) }.map { Deleted(fromJson(it.getJSONObject("route")), it.getLong("at")) }
            .filter { now - it.at < TRASH_MS && it.route.id !in present }.sortedByDescending { it.at }
    }

    private fun writeTrash(context: Context, list: List<Deleted>) =
        trashFile(context).writeText(JSONArray().apply { for (d in list) put(JSONObject().put("at", d.at).put("route", toJson(d.route))) }.toString())

    /** Удалить так, чтобы [TRASH_DAYS] дней можно было вернуть. */
    @Synchronized
    fun moveToTrash(context: Context, id: Long, now: Long = System.currentTimeMillis()) {
        val route = find(context, id) ?: return
        // Сначала в корзину: если телефон выключится посередине, поездка не пропадёт.
        writeTrash(context, trash(context, now).filterNot { it.route.id == id } + Deleted(route, now))
        delete(context, id)
    }

    @Synchronized
    fun restore(context: Context, deleted: Deleted) {
        save(context, deleted.route)
        writeTrash(context, trash(context))
    }

    @Synchronized
    fun deleteForever(context: Context, id: Long) = writeTrash(context, trash(context).filterNot { it.route.id == id })

    private fun writeAll(context: Context, list: List<RouteEntry>) {
        val array = JSONArray()
        for (e in list) array.put(toJson(e))
        loaded = null
        val f = file(context)
        f.writeText(array.toString())
        loaded = stampOf(f) to list.sortedByDescending { it.dateMillis }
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

    private fun metersFromJson(array: JSONArray?): List<EnergyMeter> =
        trimMeters(List(array?.length() ?: 0) { meterFromJson(array!!.getJSONObject(it)) })

    /** Не меньше [RouteEntry.MIN_METERS]; пустые добавленные счётчики в конце не хранятся. */
    fun trimMeters(meters: List<EnergyMeter>): List<EnergyMeter> {
        val used = maxOf(RouteEntry.MIN_METERS, meters.indexOfLast { it != EnergyMeter() } + 1)
        return List(used) { meters.getOrElse(it) { EnergyMeter() } }
    }

    private fun passengerToJson(t: PassengerTrip): JSONObject = JSONObject().apply {
        put("routeNumber", t.routeNumber)
        put("yavka", t.yavka)
        put("sdacha", t.sdacha)
        put("vehicle", t.vehicle)
        put("trainNumber", t.trainNumber)
        put("departure", t.departure)
        put("arrival", t.arrival)
        put("from", t.from)
        put("to", t.to)
    }

    private fun passengerFromJson(o: JSONObject) = PassengerTrip(
        o.optString("routeNumber"), o.optString("yavka"), o.optString("sdacha"),
        o.optString("vehicle", RouteEntry.VEHICLE_TRAIN), o.optString("trainNumber"),
        o.optString("departure"), o.optString("arrival"), o.optString("from"), o.optString("to")
    )

    private fun passengerTripsFromJson(o: JSONObject): List<PassengerTrip> {
        o.optJSONArray("passengerTrips")?.let { array -> return List(array.length()) { passengerFromJson(array.getJSONObject(it)) } }
        // Записи до версии 1.0: одно следование отдельными полями.
        if (!o.optBoolean("passengerLeg")) return emptyList()
        return listOf(
            PassengerTrip(
                yavka = o.optString("passYavka"), sdacha = o.optString("passSdacha"),
                vehicle = o.optString("passVehicle", RouteEntry.VEHICLE_TRAIN), trainNumber = o.optString("passTrainNumber"),
                departure = o.optString("passOtpravlenie"), arrival = o.optString("passPribytie")
            )
        )
    }

    private fun movesFromJson(array: JSONArray?): List<ManeuverMove> = List(array?.length() ?: 0) {
        array!!.getJSONObject(it).let { m -> ManeuverMove(m.optString("from"), m.optString("kind"), m.optString("to")) }
    }

    /** До версии 1.0 манёвры записывались внутри остановок. */
    private fun maneuversFromJson(o: JSONObject): List<Maneuver> {
        o.optJSONArray("maneuvers")?.let { array ->
            return List(array.length()) {
                val m = array.getJSONObject(it)
                Maneuver(m.optString("start"), m.optString("end"), m.optString("station"), movesFromJson(m.optJSONArray("moves")))
            }
        }
        val stops = o.optJSONArray("stops") ?: return emptyList()
        return List(stops.length()) { stops.getJSONObject(it).let { s -> Maneuver(s.optString("maneuverStart"), s.optString("maneuverEnd")) } }
            .filter { it != Maneuver() }
    }

    private fun documentsToJson(list: List<IssuedDocument>): JSONArray {
        val array = JSONArray()
        for (d in list) array.put(JSONObject().put("dateMillis", d.dateMillis).put("time", d.time).put("station", d.station).put("text", d.text)
            .put("trainNumber", d.trainNumber).put("weight", d.weight).put("axles", d.axles).put("files", JSONArray(d.files)))
        return array
    }

    private fun documentsFromJson(array: JSONArray?): List<IssuedDocument> = List(array?.length() ?: 0) {
        array!!.getJSONObject(it).let { d ->
            val files = d.optJSONArray("files")
            IssuedDocument(
                d.optLong("dateMillis"), d.optString("time"), d.optString("station"), d.optString("text"),
                d.optString("trainNumber"), d.optString("weight"), d.optString("axles"), List(files?.length() ?: 0) { i -> files!!.getString(i) }
            )
        }
    }

    /** До версии 1.39 километры "откуда" и "куда" хранились отдельно от станций и вместо них. */
    private fun place(o: JSONObject, side: String): String {
        val station = o.optString("${side}Station")
        return if (o.optBoolean("byStations", true)) station else o.optString("${side}Km").ifBlank { station }
    }

    private fun stopToJson(s: Stop): JSONObject = JSONObject().apply {
        put("place", s.place)
        put("arrival", s.arrival)
        put("departure", s.departure)
        put("warning", s.warning)
        put("sideTrack", s.sideTrack)
        put("note", s.note)
        put("offRouteArrival", s.offRouteArrival)
        put("offRouteDeparture", s.offRouteDeparture)
        put("printOffRoute", s.printOffRoute)
        put("comment", s.comment)
        put("printComment", s.printComment)
    }

    private fun stopFromJson(o: JSONObject): Stop = Stop(
        place = o.optString("place"),
        arrival = o.optString("arrival"),
        departure = o.optString("departure"),
        warning = o.optString("warning"),
        sideTrack = o.optBoolean("sideTrack"),
        note = o.optString("note"),
        offRouteArrival = o.optString("offRouteArrival"),
        offRouteDeparture = o.optString("offRouteDeparture"),
        printOffRoute = o.optBoolean("printOffRoute"),
        comment = o.optString("comment"),
        printComment = o.optBoolean("printComment")
    )

    private fun locomotiveToJson(l: TractionLocomotive): JSONObject = JSONObject().apply {
        put("series", l.series)
        put("number", l.number)
    }

    private fun locomotiveFromJson(o: JSONObject): TractionLocomotive =
        TractionLocomotive(o.optString("series"), o.optString("number"))

    private fun legToJson(l: TractionLeg): JSONObject = JSONObject().apply {
        put("kind", l.kind)
        put("from", l.from)
        put("to", l.to)
        val locosArray = JSONArray()
        for (loco in l.locomotives) locosArray.put(locomotiveToJson(loco))
        put("locomotives", locosArray)
    }

    private fun legFromJson(o: JSONObject): TractionLeg = TractionLeg(
        kind = o.optString("kind", TractionLeg.KIND_SPLOTKA),
        from = o.optString("from"),
        to = o.optString("to"),
        locomotives = run {
            val array = o.optJSONArray("locomotives") ?: JSONArray()
            buildList(array.length()) { for (i in 0 until array.length()) add(locomotiveFromJson(array.getJSONObject(i))) }
        }
    )

    private fun orderToJson(order: OrderItem): JSONObject = JSONObject().apply {
        put("number", order.number)
        put("subject", order.subject)
        val confirmersArray = JSONArray()
        for (name in order.confirmers) confirmersArray.put(name)
        put("confirmers", confirmersArray)
    }

    private fun orderFromJson(o: JSONObject): OrderItem = OrderItem(
        number = o.optString("number"),
        subject = o.optString("subject"),
        confirmers = run {
            val array = o.optJSONArray("confirmers") ?: JSONArray()
            buildList(array.length()) { for (i in 0 until array.length()) add(array.getString(i)) }
        }
    )

    private fun brakeShoeRowToJson(row: BrakeShoeRow): JSONObject = JSONObject().apply {
        put("label", row.label)
        put("coefficient", row.coefficient)
        put("axles", row.axles)
    }

    private fun brakeShoeRowFromJson(o: JSONObject): BrakeShoeRow =
        BrakeShoeRow(o.optString("label"), o.optString("coefficient"), o.optString("axles"))

    private fun trainChangeToJson(c: TrainChange): JSONObject = JSONObject().apply {
        put("place", c.place)
        put("trainNumber", c.trainNumber)
        put("nettoT", c.nettoT)
        put("bruttoT", c.bruttoT)
        put("axles", c.axles)
        put("condLength", c.condLength)
        c.brakeShoeRows?.let { rows -> put("brakeShoeRows", JSONArray().apply { for (row in rows) put(brakeShoeRowToJson(row)) }) }
        put("densityFact2", c.densityFact2)
        put("densityFact4", c.densityFact4)
    }

    private fun certificateToJson(c: ExtraCertificate): JSONObject = JSONObject().apply {
        put("trainNumber", c.trainNumber)
        put("nettoT", c.nettoT)
        put("bruttoT", c.bruttoT)
        put("axles", c.axles)
        put("brakeShoeRows", JSONArray().apply { for (row in c.brakeShoeRows) put(brakeShoeRowToJson(row)) })
        put("densityFact2", c.densityFact2)
        put("densityFact4", c.densityFact4)
        put("passed", c.passed)
    }

    private fun certificateFromJson(o: JSONObject) = ExtraCertificate(
        o.optString("trainNumber"), o.optString("nettoT"), o.optString("bruttoT"), o.optString("axles"),
        o.optJSONArray("brakeShoeRows").let { array -> List(array?.length() ?: 0) { brakeShoeRowFromJson(array!!.getJSONObject(it)) } },
        o.optString("densityFact2"), o.optString("densityFact4"), o.optBoolean("passed")
    )

    private fun trainChangeFromJson(o: JSONObject) = TrainChange(
        o.optString("place"), o.optString("trainNumber"), o.optString("nettoT"), o.optString("bruttoT"), o.optString("axles"), o.optString("condLength"),
        o.optJSONArray("brakeShoeRows")?.let { array -> List(array.length()) { brakeShoeRowFromJson(array.getJSONObject(it)) } },
        o.optString("densityFact2"), o.optString("densityFact4")
    )

    private fun brakeTestToJson(b: BrakeTest): JSONObject = JSONObject().apply {
        put("km", b.km)
        put("pk", b.pk)
        put("speed", b.speed)
    }

    private fun brakeTestFromJson(o: JSONObject): BrakeTest =
        BrakeTest(o.optString("km"), o.optString("pk"), o.optString("speed"))

    internal fun toJson(e: RouteEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("dateMillis", e.dateMillis)
        put("routeNumber", e.routeNumber)
        put("yavka", e.yavka)
        put("priemkaStart", e.priemkaStart)
        put("priemkaEnd", e.priemkaEnd)
        put("sdachaPrevCrew", e.sdachaPrevCrew)
        put("kpVyhod", e.kpVyhod)
        put("locoNumber", e.locoNumber)
        put("locoSeries", e.locoSeries)
        put("bruttoT", e.bruttoT)
        put("nettoT", e.nettoT)
        put("axles", e.axles)
        put("condLength", e.condLength)
        put("temperatureC", e.temperatureC)
        put("depotAssignment", e.depotAssignment)
        put("trainNumber", e.trainNumber)
        put("safetyDeviceType", e.safetyDeviceType)
        put("safetyDeviceNumber", e.safetyDeviceNumber)
        put("cassetteNumber", e.cassetteNumber)
        put("usavpNumber", e.usavpNumber)
        put("cardNumber", e.cardNumber)
        put("assistantDriver", e.assistantDriver)
        put("assistantBadge", e.assistantBadge)
        put("handoverRole", e.handoverRole)
        put("handoverName", e.handoverName)
        put("receiverRole", e.receiverRole)
        put("receiverName", e.receiverName)
        put("certificatePassed", e.certificatePassed)
        e.atHome?.let { put("atHome", it) }
        put("tractionMeters", metersToJson(e.tractionMeters))
        put("regenMeters", metersToJson(e.regenMeters))
        put("tractionMetersOk", e.tractionMetersOk)
        put("regenMetersOk", e.regenMetersOk)
        put("metersInHundredths", e.metersInHundredths)
        put("branch", e.branch)
        val restrictionsArray = JSONArray()
        for (r in e.speedRestrictions) restrictionsArray.put(JSONObject().put("place", r.place).put("speed", r.speed))
        put("speedRestrictions", restrictionsArray)
        put("fromStation", e.fromStation)
        put("toStation", e.toStation)
        put("direction", if (e.direction == Direction.EVEN) "чётное" else "нечётное")
        val stopsArray = JSONArray()
        for (s in e.stops) stopsArray.put(stopToJson(s))
        put("stops", stopsArray)
        put("kpZahod", e.kpZahod)
        put("sdachaStart", e.sdachaStart)
        put("sdachaEnd", e.sdachaEnd)
        put("sdachaFinal", e.sdachaFinal)
        val passengerArray = JSONArray()
        for (t in e.passengerTrips) passengerArray.put(passengerToJson(t))
        put("passengerTrips", passengerArray)
        val legsArray = JSONArray()
        for (l in e.tractionLegs) legsArray.put(legToJson(l))
        put("tractionLegs", legsArray)
        val ordersArray = JSONArray()
        for (order in e.orders) ordersArray.put(orderToJson(order))
        put("orders", ordersArray)
        put("notes", e.notes)
        val maneuversArray = JSONArray()
        for (m in e.maneuvers) {
            val moves = JSONArray()
            for (move in m.moves) moves.put(JSONObject().put("from", move.from).put("kind", move.kind).put("to", move.to))
            maneuversArray.put(JSONObject().put("start", m.start).put("end", m.end).put("station", m.station).put("moves", moves))
        }
        put("maneuvers", maneuversArray)
        val brakeShoeArray = JSONArray()
        for (row in e.brakeShoeRows) brakeShoeArray.put(brakeShoeRowToJson(row))
        put("brakeShoeRows", brakeShoeArray)
        put("densityFact2", e.densityFact2)
        put("densityFact4", e.densityFact4)
        e.passedTrain?.let { put("passedTrain", it) }
        put("mountainBrakeCalc", e.mountainBrakeCalc)
        put("extraCertificates", JSONArray().apply { for (c in e.extraCertificates) put(certificateToJson(c)) })
        put("trainChanges", JSONArray().apply { for (change in e.trainChanges) put(trainChangeToJson(change)) })
        val brakeTestsArray = JSONArray()
        for (b in e.brakeTests) brakeTestsArray.put(brakeTestToJson(b))
        put("brakeTests", brakeTestsArray)
        put("autopilotPercent", e.autopilotPercent)
        put("autopilotTrips", JSONArray().apply {
            e.autopilotTrips.forEach { put(JSONObject().put("totalKm", it.totalKm).put("autopilotKm", it.autopilotKm)) }
        })
        put("dokDecoding", e.dokDecoding)
        put("brakeCertificates", documentsToJson(e.brakeCertificates))
        put("warningForms", documentsToJson(e.warningForms))
        put("reports", documentsToJson(e.reports))
        put("otherDocuments", documentsToJson(e.otherDocuments))
    }

    internal fun fromJson(o: JSONObject): RouteEntry {
        val stopsArray = o.optJSONArray("stops") ?: JSONArray()
        val stops = buildList(stopsArray.length()) {
            for (i in 0 until stopsArray.length()) add(stopFromJson(stopsArray.getJSONObject(i)))
        }
        return RouteEntry(
            id = o.optLong("id"),
            dateMillis = o.optLong("dateMillis"),
            routeNumber = o.optString("routeNumber"),
            yavka = o.optString("yavka"),
            priemkaStart = o.optString("priemkaStart"),
            priemkaEnd = o.optString("priemkaEnd"),
            sdachaPrevCrew = o.optString("sdachaPrevCrew"),
            kpVyhod = o.optString("kpVyhod"),
            locoNumber = o.optString("locoNumber"),
            locoSeries = o.optString("locoSeries"),
            bruttoT = o.optString("bruttoT"),
            nettoT = o.optString("nettoT"),
            axles = o.optString("axles"),
            condLength = o.optString("condLength"),
            temperatureC = o.optString("temperatureC"),
            depotAssignment = o.optString("depotAssignment"),
            trainNumber = o.optString("trainNumber"),
            safetyDeviceType = o.optString("safetyDeviceType"),
            safetyDeviceNumber = o.optString("safetyDeviceNumber"),
            cassetteNumber = o.optString("cassetteNumber"),
            usavpNumber = o.optString("usavpNumber"),
            cardNumber = o.optString("cardNumber"),
            assistantDriver = o.optString("assistantDriver"),
            assistantBadge = o.optString("assistantBadge"),
            handoverRole = o.optString("handoverRole"),
            handoverName = o.optString("handoverName"),
            receiverRole = o.optString("receiverRole"),
            receiverName = o.optString("receiverName"),
            certificatePassed = o.optBoolean("certificatePassed"),
            atHome = if (o.has("atHome")) o.getBoolean("atHome") else null,
            tractionMeters = metersFromJson(o.optJSONArray("tractionMeters")),
            regenMeters = metersFromJson(o.optJSONArray("regenMeters")),
            tractionMetersOk = o.optBoolean("tractionMetersOk", true),
            regenMetersOk = o.optBoolean("regenMetersOk", true),
            metersInHundredths = o.optBoolean("metersInHundredths", true),
            branch = o.optString("branch"),
            speedRestrictions = run {
                val array = o.optJSONArray("speedRestrictions") ?: JSONArray()
                List(array.length()) { array.getJSONObject(it).let { r -> SpeedRestriction(r.optString("place"), r.optString("speed")) } }
            },
            fromStation = place(o, "from"),
            toStation = place(o, "to"),
            direction = if (o.optString("direction") == "нечётное") Direction.ODD else Direction.EVEN,
            stops = stops,
            kpZahod = o.optString("kpZahod"),
            sdachaStart = o.optString("sdachaStart"),
            sdachaEnd = o.optString("sdachaEnd"),
            sdachaFinal = o.optString("sdachaFinal"),
            passengerTrips = passengerTripsFromJson(o),
            tractionLegs = run {
                val array = o.optJSONArray("tractionLegs") ?: JSONArray()
                buildList(array.length()) { for (i in 0 until array.length()) add(legFromJson(array.getJSONObject(i))) }
            },
            orders = run {
                val array = o.optJSONArray("orders") ?: JSONArray()
                buildList(array.length()) { for (i in 0 until array.length()) add(orderFromJson(array.getJSONObject(i))) }
            },
            notes = o.optString("notes"),
            maneuvers = maneuversFromJson(o),
            brakeShoeRows = run {
                val array = o.optJSONArray("brakeShoeRows")
                if (array == null) {
                    BrakeShoeCategories.DEFAULT
                } else {
                    buildList(array.length()) { for (i in 0 until array.length()) add(brakeShoeRowFromJson(array.getJSONObject(i))) }
                }
            },
            densityFact2 = o.optString("densityFact2"),
            densityFact4 = o.optString("densityFact4"),
            mountainBrakeCalc = o.optBoolean("mountainBrakeCalc"),
            passedTrain = if (o.has("passedTrain")) o.optInt("passedTrain") else null,
            extraCertificates = o.optJSONArray("extraCertificates").let { array -> List(array?.length() ?: 0) { certificateFromJson(array!!.getJSONObject(it)) } },
            trainChanges = o.optJSONArray("trainChanges").let { array -> List(array?.length() ?: 0) { trainChangeFromJson(array!!.getJSONObject(it)) } },
            brakeTests = run {
                val array = o.optJSONArray("brakeTests") ?: JSONArray()
                buildList(array.length()) { for (i in 0 until array.length()) add(brakeTestFromJson(array.getJSONObject(i))) }
            },
            autopilotPercent = o.optString("autopilotPercent"),
            autopilotTrips = o.optJSONArray("autopilotTrips").let { array ->
                List(array?.length() ?: 0) { array!!.getJSONObject(it).let { t -> AutopilotTrip(t.optString("totalKm"), t.optString("autopilotKm")) } }
            },
            dokDecoding = o.optString("dokDecoding"),
            brakeCertificates = documentsFromJson(o.optJSONArray("brakeCertificates")),
            warningForms = documentsFromJson(o.optJSONArray("warningForms")),
            reports = documentsFromJson(o.optJSONArray("reports")),
            otherDocuments = documentsFromJson(o.optJSONArray("otherDocuments"))
        )
    }
}

/**
 * Черновик записи, пока машинист переходит между вкладками "Нового маршрута". В RoutesStore
 * запись попадает только по "Сохранить" на хабе (RouteEntryActivity), но изменённый черновик
 * сразу пишется и в отдельный файл: поездка длится часами, телефон за это время может выгрузить
 * приложение или разрядиться.
 */
object RouteDraftStore {
    private const val FILE_NAME = "draft.json"

    var draft: RouteEntry? = null
        private set
    private var original: RouteEntry? = null

    val hasChanges: Boolean get() = draft != original

    private fun file(context: Context) = AtomicFile(File(context.filesDir, FILE_NAME))

    fun open(entry: RouteEntry) {
        original = entry
        draft = entry
    }

    fun update(context: Context, entry: RouteEntry) {
        if (entry == draft) return
        draft = entry
        if (hasChanges) file(context).writeText(RoutesStore.toJson(entry).toString()) else file(context).delete()
    }

    /** Несохранённый черновик с диска — null, если его нет. */
    fun pending(context: Context): RouteEntry? {
        val f = file(context)
        if (!f.baseFile.exists()) return null
        return try {
            RoutesStore.fromJson(JSONObject(f.readFully().toString(Charsets.UTF_8)))
        } catch (e: JSONException) {
            null
        }
    }

    /** Черновик из памяти, а если приложение было выгружено — с диска. */
    fun currentOrRestore(context: Context): RouteEntry? {
        if (draft == null) {
            pending(context)?.let {
                original = RoutesStore.find(context, it.id)
                draft = it
            }
        }
        return draft
    }

    fun close(context: Context) {
        draft = null
        original = null
        file(context).delete()
    }
}

/** Запись целиком или никак: при сбое посреди записи остаётся прежний файл. */
private fun AtomicFile.writeText(text: String) {
    val stream = startWrite()
    try {
        stream.write(text.toByteArray(Charsets.UTF_8))
        finishWrite(stream)
    } catch (e: IOException) {
        failWrite(stream)
        throw e
    }
}
