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

/** Одно ограничение скорости: станция или километр и скорость. */
data class SpeedRestriction(val place: String = "", val speed: String = "") {
    companion object {
        val SPEEDS = listOf("15", "25", "40", "50", "60", "70")
    }
}

/** Одна остановка в пути следования — станция/км + время прибытия/отправления (ТЗ — образец
 *  из маршрутного листа, строки "станция или км"/приб/отпр/простой; простой считается сам —
 *  отправление минус прибытие, см. RouteJourneyActivity.idleMinutes). [warning] и
 *  [maneuverStart]/[maneuverEnd] — машинист: "предупреждение, маневровая работа — это все
 *  должно быть" (и то, и другое относится именно к конкретной остановке, не к поездке в
 *  целом). */
data class Stop(
    val place: String = "",
    val arrival: String = "",
    val departure: String = "",
    val warning: String = "",
    val maneuverStart: String = "",
    val maneuverEnd: String = "",
    /** Принимали на боковой путь (столбец "бок."). */
    val sideTrack: Boolean = false
) {
    /** Стоянка; null, если нет прибытия или отправления (первая и последняя станции). */
    fun idleMinutes(): Int? = WorkTime.between(arrival, departure)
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
        const val KIND_DOUBLE = "Двойная тяга"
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

/** Один пункт в "Нажатие колодок" — достижимое нажатие по категории вагонов (справка ВУ-45).
 *  [coefficient] и [label] — из фиксированного списка категорий настоящего маршрутного листа
 *  (см. doc-комментарий у BrakeShoeCategories), [axles] — машинист вводит сам. Произвольная
 *  категория (не из списка) — [label] пустой, коэффициент вводится тоже вручную в [coefficient]
 *  как текст. */
data class BrakeShoeRow(val label: String = "", val coefficient: String = "", val axles: String = "")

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
 * Одна запись маршрутного листа. Набор полей и их названия — по образцу настоящего
 * маршрутного листа, который прислал машинист (файл "09._Сентябрь_2026_г..xlsx"). Файл
 * машинист присылал только как ОБРАЗЕЦ набора полей — он специально попросил НЕ делать это
 * похожим на таблицу-эксель, а отдельными окнами ввода, и ещё раз уточнил: НЕ одной длинной
 * формой, а отдельными вкладками-кнопками (RouteEntryActivity — хаб с кнопками "Приёмка"/
 * "Электроэнергия"/"В пути следования"/"Следование пассажиром", каждая — свой Activity, см.
 * RouteDraftStore про то, как они делят один черновик записи).
 *
 * Это отдельное приложение ("Маршруты") — машинист явно попросил разделить его с "Ведением
 * поезда" (GPS/профиль/сигналы), а не делать общий хаб на все разделы программы.
 *
 * Поля сгруппированы по тем же четырём вкладкам:
 *  - Приёмка: явка, начало/окончание приёмки эл-за, выход КП + сами данные электровоза
 *    (№, серия, вес, оси, усл. длина).
 *  - Электроэнергия: по 4 счётчика тяги и 4 счётчика рекуперации, "принято"/"сдано" каждый.
 *  - В пути следования: сам маршрут (откуда-куда/направление) + список остановок + хвост
 *    поездки (заход КП, сдача электровоза, сдача окончательная).
 *  - Следование пассажиром: когда бригада едет не за управлением, а как пассажир — своё
 *    время (явка/сдача/отправление/прибытие) + способ (поезд № или УАЗ).
 *  - Справка: следование сплоткой/толкачом/двойной тягой (список), приказы и примечания
 *    (список), требуемые ручные оси, горный/равнинный (+ расчёт ТБ), плотность поезда,
 *    проба тормозов (список), % автоведения, ДОК/расшифровка.
 *
 * [direction] — НЕ ручной выбор (машинист: "чётно это уже само определяется") — вычисляется
 * автоматически из "откуда"/"куда" (растут км от "откуда" к "куда" — чётное, убывают —
 * нечётное).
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
    val handoverRole: String = "",
    val handoverName: String = "",
    /** Кому сдан локомотив (строка "Принял") и передана ли ему справка ВУ-45: это отдельная
     *  отметка — принять могут и без передачи справки. */
    val receiverRole: String = "",
    val receiverName: String = "",
    val certificatePassed: Boolean = false,
    // Электроэнергия
    val tractionMeters: List<EnergyMeter> = List(4) { EnergyMeter() },
    val regenMeters: List<EnergyMeter> = List(4) { EnergyMeter() },
    val tractionMetersOk: Boolean = true,
    val regenMetersOk: Boolean = true,
    /** Последние две цифры счётчиков — сотые доли; иначе последняя цифра — десятые. */
    val metersInHundredths: Boolean = true,
    // В пути следования
    val byStations: Boolean = true,
    val fromStation: String = "",
    val toStation: String = "",
    val fromKm: String = "",
    val toKm: String = "",
    val direction: Direction = Direction.EVEN,
    /** Ветка после Карымской, выбранная вручную: нужна, когда вместо станций указаны километры. */
    val branch: String = "",
    val stops: List<Stop> = emptyList(),
    val speedRestrictions: List<SpeedRestriction> = emptyList(),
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
    val passTrainNumber: String = "",
    // Справка
    val tractionLegs: List<TractionLeg> = emptyList(),
    val orders: List<OrderItem> = emptyList(),
    val requiredHandBrakeAxles: String = "",
    val brakeShoeRows: List<BrakeShoeRow> = BrakeShoeCategories.DEFAULT,
    val terrainProfile: String = TERRAIN_PLAIN,
    val densityTableValue: String = "",
    val densityFact2: String = "",
    val densityFact4: String = "",
    val brakeTests: List<BrakeTest> = emptyList(),
    val autopilotPercent: String = "",
    val dokDecoding: String = ""
) {
    companion object {
        const val VEHICLE_TRAIN = "Поезд"
        const val VEHICLE_CAR = "Авто (УАЗ)"
        const val ROLE_WARMER = "прогр."
        const val TERRAIN_PLAIN = "Равнинный"
        const val TERRAIN_MOUNTAIN = "Горный"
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
    fun passengerMinutes(): Int? = if (passengerLeg) WorkTime.between(passYavka, passSdacha) else null

    val meterDivisor: Double get() = if (metersInHundredths) 100.0 else 10.0

    fun startKm(): Int? = LineStations.kmOf(if (byStations) fromStation else fromKm)

    fun endKm(): Int? = LineStations.kmOf(if (byStations) toStation else toKm)

    fun isEven(): Boolean? {
        val from = startKm() ?: return null
        val to = endKm() ?: return null
        return if (from == to) null else to > from
    }

    /** Ветка по станциям поездки, а если везде километры — выбранная вручную. */
    fun lineBranch(): String? =
        ((if (byStations) listOf(fromStation, toStation) else emptyList()) + stops.map { it.place } + speedRestrictions.map { it.place })
            .firstNotNullOfOrNull { LineStations.branchOf(it) } ?: branch.ifBlank { null }

    fun firstDeparture(): String? = stops.firstOrNull { it.departure.isNotBlank() }?.departure

    fun lastArrival(): String? = stops.lastOrNull { it.arrival.isNotBlank() }?.arrival

    fun idleMinutes(): Int = stops.sumOf { it.idleMinutes() ?: 0 }

    fun maneuverMinutes(): Int = stops.sumOf { WorkTime.between(it.maneuverStart, it.maneuverEnd) ?: 0 }

    /** Поезда, для которых норма считается "резервом". */
    fun isReserveForNorm(): Boolean = trainNumber.toIntOrNull()?.let { it in 4001..4998 || it in 8901..8998 } ?: false

    private fun timesLines(): List<String> {
        fun part(label: String, value: String) = value.takeIf { it.isNotBlank() }?.let { "$label $it" }
        val crew = listOfNotNull(
            part("явка", yavka), part("сдача пред. бригады", sdachaPrevCrew),
            priemkaStart.takeIf { it.isNotBlank() || priemkaEnd.isNotBlank() }
                ?.let { "приёмка ${it.ifBlank { "—" }}-${priemkaEnd.ifBlank { "—" }}" },
            part("выход КП", kpVyhod), part("заход КП", kpZahod),
            sdachaStart.takeIf { it.isNotBlank() || sdachaEnd.isNotBlank() }
                ?.let { "сдача эл-за ${it.ifBlank { "—" }}-${sdachaEnd.ifBlank { "—" }}" },
            part("сдача", sdachaFinal)
        )
        val result = mutableListOf<String>()
        if (crew.isNotEmpty()) result.add("Время: " + crew.joinToString("; "))
        workMinutes()?.let { result.add("Рабочее время: ${WorkTime.format(it)}") }
        if (passengerLeg) {
            val vehicle = if (passVehicle == VEHICLE_TRAIN) "поезд №${passTrainNumber.ifBlank { "?" }}" else passVehicle
            val passenger = listOfNotNull(
                vehicle, part("явка", passYavka), part("отпр.", passOtpravlenie),
                part("приб.", passPribytie), part("сдача", passSdacha),
                passengerMinutes()?.let { "всего ${WorkTime.format(it)}" }
            )
            result.add("Пассажиром: " + passenger.joinToString("; "))
        }
        return result
    }

    private fun meterLines(title: String, meters: List<EnergyMeter>, traction: Boolean): List<String> =
        meters.mapIndexedNotNull { i, m ->
            if (m.prinyato.isBlank() && m.sdano.isBlank()) return@mapIndexedNotNull null
            val note = EnergyCheck.note(m, traction, meterDivisor).let { if (it.isEmpty()) "" else "; $it" }
            "$title ${i + 1}: принято ${m.prinyato.ifBlank { "—" }}, сдано ${m.sdano.ifBlank { "—" }}$note"
        }

    /** Расчётное число вагонов — машинист: "сколько это в грузовых вагонах, сколько в
     *  пассажирских" — грузовые считаются по осям (оси÷4), пассажирские по длине (длина÷25),
     *  как в настоящем маршрутном листе (формулы E9/F9). */
    fun freightWagonsEstimate(): Double? = axles.toDoubleOrNull()?.div(4.0)

    fun passengerWagonsEstimate(): Double? = lengthMeters()?.div(25.0)

    /** Расчёт ТБ (справка ВУ-45) — машинист подтвердил: "0,8 равнины, 1,6 горный, 0,3
     *  равнинный, 0,6 горный" по нагрузке на ось (вес/оси): меньше 10 т/ось — 0,8%/1,6%,
     *  иначе — 0,3%/0,6%; результат = вес Х процент ÷ 100. null, если веса или осей ещё нет. */
    fun brakeCalc(): Triple<Double, Double, Double>? {
        val weight = bruttoT.toDoubleOrNull() ?: return null
        val axlesCount = axles.toDoubleOrNull() ?: return null
        if (axlesCount == 0.0) return null
        val loadPerAxle = weight / axlesCount
        val percent = if (terrainProfile == TERRAIN_MOUNTAIN) {
            if (loadPerAxle < 10.0) 1.6 else 0.6
        } else {
            if (loadPerAxle < 10.0) 0.8 else 0.3
        }
        return Triple(weight, percent, weight * percent / 100.0)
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
            val c = row.coefficient.toDoubleOrNull() ?: continue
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

    private fun routeLabel(): String =
        if (byStations) "${fromStation.ifBlank { "?" }} - ${toStation.ifBlank { "?" }}"
        else "${fromKm.ifBlank { "?" }} км - ${toKm.ifBlank { "?" }} км"

    /** "Распечатка" — машинист: "я не вижу, где вкладка, чтобы можно было распечатывать" —
     *  сводный текст поездки (как AG1 в настоящем файле: дата/участок/электровоз/вес/времена/
     *  передача справки ВУ-45/расчёт ТБ/нажатие колодок/приказы), плюс [stopsLog] для журнала
     *  остановок (как AG13). [driverName]/[driverBadge]/[driverColumn] — данные машиниста,
     *  они не меняются от поездки к поездке, поэтому хранятся отдельно от RouteEntry
     *  (см. DriverSettings), а не вводятся здесь каждый раз. */
    fun printoutHeader(driverName: String, driverBadge: String, driverColumn: String): String {
        val lines = mutableListOf<String>()
        lines.add("Дата ${MoscowTime.format("dd.MM.yyyy").format(dateMillis)}" +
            (routeNumber.takeIf { it.isNotBlank() }?.let { "  № маршрута $it" } ?: "") +
            "  Участок: ${routeLabel()}" +
            (temperatureC.takeIf { it.isNotBlank() }?.let { "; t=$it°C" } ?: ""))
        lines.add("Локомотив: ${locoSeries.ifBlank { "?" }} №${locoNumber.ifBlank { "?" }}" +
            (depotAssignment.takeIf { it.isNotBlank() }?.let { "; Депо приписки: $it" } ?: ""))
        val devicePart = buildString {
            if (safetyDeviceType.isNotBlank() || safetyDeviceNumber.isNotBlank()) {
                append(safetyDeviceType)
                if (safetyDeviceNumber.isNotBlank()) append(" №$safetyDeviceNumber")
            }
            safetySystem()?.let { append("; приб. безоп.: $it") }
            if (cassetteNumber.isNotBlank()) append(if (isEmpty()) "Кассета №$cassetteNumber" else "; КР/МП №$cassetteNumber")
            if (usavpNumber.isNotBlank()) append(if (isEmpty()) "УСАВП №$usavpNumber" else "; УСАВП №$usavpNumber")
            if (cardNumber.isNotBlank()) append(if (isEmpty()) "ЭК К:$cardNumber" else "; ЭК К:$cardNumber")
        }
        if (devicePart.isNotBlank()) lines.add(devicePart)
        lines.add("Поезд №${trainNumber.ifBlank { "?" }}; вес нт/бр: ${nettoT.ifBlank { "?" }}/${bruttoT.ifBlank { "?" }}; осей ${axles.ifBlank { "?" }}; усл. дл. ${condLength.ifBlank { "?" }}" +
            (lengthMeters()?.let { " (${trimPrintNum(it)} м)" } ?: ""))
        lines.addAll(timesLines())
        lines.addAll(meterLines("Тяга", tractionMeters, traction = true))
        lines.addAll(meterLines("Рекуперация", regenMeters, traction = false))
        EnergyCheck.total(tractionMeters, if (regenMetersOk) regenMeters else emptyList(), meterDivisor)?.let { lines.add("Итого: $it") }
        if (handoverRole.isNotBlank() || handoverName.isNotBlank()) {
            lines.add("Сдал: ${handoverRole} ${handoverName}".trim())
        }
        if (receiverRole.isNotBlank() || receiverName.isNotBlank()) {
            lines.add("Принял: $receiverRole $receiverName".trim())
        }
        if (certificatePassed) {
            lines.add("Справку об обеспечении поезда №${trainNumber.ifBlank { "?" }} тормозами с фактическим" +
                " нажатием ${trimPrintNum(brakeShoeTotals().totalForce)} передал ${receiverLabel()}")
        }
        brakeCalc()?.let { (weight, percent, result) ->
            lines.add("Расчёт ТБ: ${trimPrintNum(weight)} Х ${trimPrintNum(percent)} ÷ 100 = ${trimPrintNum(result)}")
        }
        if (brakeTests.isNotEmpty()) {
            lines.add("Проба тормозов: " + brakeTests.joinToString("; ") { "км ${it.km} пк ${it.pk}, ${it.speed} км/ч" })
        }
        val restrictions = speedRestrictions.filter { it.place.isNotBlank() }
        if (restrictions.isNotEmpty()) {
            lines.add("Ограничения скорости: " + restrictions.joinToString("; ") { r ->
                r.place + (if (r.place.toIntOrNull() != null) " км" else "") + " — ${r.speed.ifBlank { "?" }} км/ч"
            })
        }
        if (assistantDriver.isNotBlank()) lines.add("ТЧПМ $assistantDriver")
        if (orders.isNotEmpty()) {
            lines.add("Приказы:")
            for (order in orders) {
                val confirmersPart = order.confirmers.filter { it.isNotBlank() }.joinToString(", ")
                lines.add("  №${order.number} — ${order.subject}" + (confirmersPart.takeIf { it.isNotBlank() }?.let { " (дал: $it)" } ?: ""))
            }
        }
        lines.add("ТЧМ $driverName; таб. №$driverBadge; колонна №$driverColumn; подпись _______")
        return lines.joinToString("\n")
    }

    /** Журнал остановок (как AG13 — TEXTJOIN по станциям в пути). */
    fun stopsLog(): String {
        if (stops.isEmpty()) return "(остановок нет)"
        return stops.joinToString("\n") { stop ->
            val maneuver = stop.maneuverStart.isNotBlank() || stop.maneuverEnd.isNotBlank()
            val prefix = if (maneuver) "ман. " else ""
            val place = stop.place.ifBlank { "?" }
            val times = "приб. ${stop.arrival.ifBlank { "—" }}  отпр. ${stop.departure.ifBlank { "—" }}"
            val maneuverPart = if (maneuver) "  манёвры ${stop.maneuverStart.ifBlank { "—" }}-${stop.maneuverEnd.ifBlank { "—" }}" else ""
            val sidePart = if (stop.sideTrack) "  боковой" else ""
            val warningPart = stop.warning.takeIf { it.isNotBlank() }?.let { "  предупр.: $it" } ?: ""
            "$prefix$place  $times$sidePart$maneuverPart$warningPart"
        }
    }

    private fun trimPrintNum(value: Double): String {
        val rounded = Math.round(value * 100) / 100.0
        return if (rounded == Math.floor(rounded)) rounded.toInt().toString() else rounded.toString()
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

/** Хранилище записей маршрута — приватный JSON-файл в filesDir приложения. */
object RoutesStore {
    private const val FILE_NAME = "routes.json"

    private fun file(context: Context) = AtomicFile(File(context.filesDir, FILE_NAME))

    fun loadAll(context: Context): List<RouteEntry> {
        val f = file(context)
        if (!f.baseFile.exists()) return emptyList()
        val array = JSONArray(f.readFully().toString(Charsets.UTF_8))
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
        file(context).writeText(array.toString())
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
        put("warning", s.warning)
        put("maneuverStart", s.maneuverStart)
        put("maneuverEnd", s.maneuverEnd)
        put("sideTrack", s.sideTrack)
    }

    private fun stopFromJson(o: JSONObject): Stop = Stop(
        place = o.optString("place"),
        arrival = o.optString("arrival"),
        departure = o.optString("departure"),
        warning = o.optString("warning"),
        maneuverStart = o.optString("maneuverStart"),
        maneuverEnd = o.optString("maneuverEnd"),
        sideTrack = o.optBoolean("sideTrack")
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
        put("handoverRole", e.handoverRole)
        put("handoverName", e.handoverName)
        put("receiverRole", e.receiverRole)
        put("receiverName", e.receiverName)
        put("certificatePassed", e.certificatePassed)
        put("tractionMeters", metersToJson(e.tractionMeters))
        put("regenMeters", metersToJson(e.regenMeters))
        put("tractionMetersOk", e.tractionMetersOk)
        put("regenMetersOk", e.regenMetersOk)
        put("metersInHundredths", e.metersInHundredths)
        put("branch", e.branch)
        val restrictionsArray = JSONArray()
        for (r in e.speedRestrictions) restrictionsArray.put(JSONObject().put("place", r.place).put("speed", r.speed))
        put("speedRestrictions", restrictionsArray)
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
        val legsArray = JSONArray()
        for (l in e.tractionLegs) legsArray.put(legToJson(l))
        put("tractionLegs", legsArray)
        val ordersArray = JSONArray()
        for (order in e.orders) ordersArray.put(orderToJson(order))
        put("orders", ordersArray)
        put("requiredHandBrakeAxles", e.requiredHandBrakeAxles)
        val brakeShoeArray = JSONArray()
        for (row in e.brakeShoeRows) brakeShoeArray.put(brakeShoeRowToJson(row))
        put("brakeShoeRows", brakeShoeArray)
        put("terrainProfile", e.terrainProfile)
        put("densityTableValue", e.densityTableValue)
        put("densityFact2", e.densityFact2)
        put("densityFact4", e.densityFact4)
        val brakeTestsArray = JSONArray()
        for (b in e.brakeTests) brakeTestsArray.put(brakeTestToJson(b))
        put("brakeTests", brakeTestsArray)
        put("autopilotPercent", e.autopilotPercent)
        put("dokDecoding", e.dokDecoding)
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
            handoverRole = o.optString("handoverRole"),
            handoverName = o.optString("handoverName"),
            receiverRole = o.optString("receiverRole"),
            receiverName = o.optString("receiverName"),
            certificatePassed = o.optBoolean("certificatePassed"),
            tractionMeters = metersFromJson(o.optJSONArray("tractionMeters") ?: JSONArray(), 4),
            regenMeters = metersFromJson(o.optJSONArray("regenMeters") ?: JSONArray(), 4),
            tractionMetersOk = o.optBoolean("tractionMetersOk", true),
            regenMetersOk = o.optBoolean("regenMetersOk", true),
            metersInHundredths = o.optBoolean("metersInHundredths", true),
            branch = o.optString("branch"),
            speedRestrictions = run {
                val array = o.optJSONArray("speedRestrictions") ?: JSONArray()
                List(array.length()) { array.getJSONObject(it).let { r -> SpeedRestriction(r.optString("place"), r.optString("speed")) } }
            },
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
            passTrainNumber = o.optString("passTrainNumber"),
            tractionLegs = run {
                val array = o.optJSONArray("tractionLegs") ?: JSONArray()
                buildList(array.length()) { for (i in 0 until array.length()) add(legFromJson(array.getJSONObject(i))) }
            },
            orders = run {
                val array = o.optJSONArray("orders") ?: JSONArray()
                buildList(array.length()) { for (i in 0 until array.length()) add(orderFromJson(array.getJSONObject(i))) }
            },
            requiredHandBrakeAxles = o.optString("requiredHandBrakeAxles"),
            brakeShoeRows = run {
                val array = o.optJSONArray("brakeShoeRows")
                if (array == null) {
                    BrakeShoeCategories.DEFAULT
                } else {
                    buildList(array.length()) { for (i in 0 until array.length()) add(brakeShoeRowFromJson(array.getJSONObject(i))) }
                }
            },
            terrainProfile = o.optString("terrainProfile", RouteEntry.TERRAIN_PLAIN),
            densityTableValue = o.optString("densityTableValue"),
            densityFact2 = o.optString("densityFact2"),
            densityFact4 = o.optString("densityFact4"),
            brakeTests = run {
                val array = o.optJSONArray("brakeTests") ?: JSONArray()
                buildList(array.length()) { for (i in 0 until array.length()) add(brakeTestFromJson(array.getJSONObject(i))) }
            },
            autopilotPercent = o.optString("autopilotPercent"),
            dokDecoding = o.optString("dokDecoding")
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
