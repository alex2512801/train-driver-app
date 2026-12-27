package ru.traindriver.routes.route

import kotlin.math.abs

/** Изменение состава в пути: на станции [place] прицепили или отцепили вагоны. Дальше поезд идёт с этими
 *  данными до следующего изменения. Пустое поле — осталось прежним. */
data class TrainChange(
    val place: String = "",
    val trainNumber: String = "",
    val nettoT: String = "",
    val bruttoT: String = "",
    val axles: String = "",
    val condLength: String = "",
    /** Справка ВУ-45 на этот состав; null — её ещё не правили, показываются оси предыдущего состава. */
    val brakeShoeRows: List<BrakeShoeRow>? = null,
    val densityFact2: String = "",
    val densityFact4: String = ""
)

/** Ещё одна справка ВУ-45: первую уже отдали, подписывают вторую. Поезд у неё свой, на норму и
 *  распечатку она не влияет. */
data class ExtraCertificate(
    val trainNumber: String = "",
    val nettoT: String = "",
    val bruttoT: String = "",
    val axles: String = "",
    val brakeShoeRows: List<BrakeShoeRow> = BrakeShoeCategories.DEFAULT,
    val densityFact2: String = "",
    val densityFact4: String = "",
    /** Именно её передают следующей бригаде. */
    val passed: Boolean = false
)

/** Справка, которую передают: отмеченная, а если не отметили никакую — на последний состав. */
fun RouteEntry.passedCertificate(): RouteEntry =
    extraCertificates.firstOrNull { it.passed }?.let { withCertificate(it) } ?: compositions().let { it.getOrNull(passedTrain ?: -1) ?: it.last() }

/** Отметка "передаю" стоит на справке [index] (сначала составы, потом добавленные справки). */
fun RouteEntry.isPassed(index: Int): Boolean {
    if (!certificatePassed) return false
    val trains = trainChanges.size + 1
    val extra = extraCertificates.indexOfFirst { it.passed }
    return index == if (extra >= 0) trains + extra else passedTrain?.takeIf { it < trains } ?: (trains - 1)
}

/** Отметка бывает только на одной справке: с остальных она снимается. */
fun RouteEntry.withPassed(index: Int, passed: Boolean): RouteEntry {
    val trains = trainChanges.size + 1
    return copy(
        certificatePassed = passed, passedTrain = index.takeIf { passed && it < trains - 1 },
        extraCertificates = extraCertificates.mapIndexed { i, c -> c.copy(passed = passed && trains + i == index) }
    )
}

/** Та же поездка с поездом из справки [c]: по ней считается всё, что есть в разделе "ВУ-45". */
fun RouteEntry.withCertificate(c: ExtraCertificate): RouteEntry = copy(
    trainChanges = emptyList(), trainNumber = c.trainNumber, nettoT = c.nettoT, bruttoT = c.bruttoT, axles = c.axles,
    brakeShoeRows = c.brakeShoeRows, densityFact2 = c.densityFact2, densityFact4 = c.densityFact4
)

/** Поезд с такими данными едет от [fromKm] до [toKm]. */
class TrainStretch(val train: RouteEntry, val fromKm: Int, val toKm: Int) {
    val km: Int get() = abs(toKm - fromKm)
}

/** Поезд до первого изменения и после каждого: в остальном это та же поездка. */
fun RouteEntry.compositions(): List<RouteEntry> = trainChanges.runningFold(copy(trainChanges = emptyList())) { before, change ->
    before.copy(
        trainNumber = change.trainNumber.ifBlank { before.trainNumber }, nettoT = change.nettoT.ifBlank { before.nettoT },
        bruttoT = change.bruttoT.ifBlank { before.bruttoT }, axles = change.axles.ifBlank { before.axles },
        condLength = change.condLength.ifBlank { before.condLength },
        brakeShoeRows = change.brakeShoeRows ?: before.brakeShoeRows,
        densityFact2 = change.densityFact2, densityFact4 = change.densityFact4
    )
}

/** Чем состав после изменения отличается от прежнего: "брутто −1200 т, осей −48". */
fun RouteEntry.differenceFrom(before: RouteEntry): String {
    fun part(name: String, old: String, new: String, unit: String = ""): String? {
        val difference = (new.toIntOrNull() ?: return null) - (old.toIntOrNull() ?: return null)
        return if (difference == 0) null else "$name ${if (difference > 0) "+" else "−"}${abs(difference)}$unit"
    }
    return listOfNotNull(
        part("нетто", before.nettoT, nettoT, " т"), part("брутто", before.bruttoT, bruttoT, " т"),
        part("осей", before.axles, axles), part("усл. длина", before.condLength, condLength),
        "поезд №$trainNumber вместо №${before.trainNumber}".takeIf { before.trainNumber.isNotBlank() && before.trainNumber != trainNumber }
    ).joinToString(", ")
}

/** Справка ВУ-45 относится к этому составу: её оси сходятся с осями поезда. */
fun RouteEntry.certificateFits(): Boolean = brakeShoeTotals().let { it.totalAxles > 0 && it.axlesMismatch == 0.0 }

/** Потребное нажатие, которое пишется в справку: ступень, выделенная в таблице «Требуемое нажатие»;
 *  если не хватает и на 0,28 — нажатие по 0,33. */
fun RouteEntry.certificateForce(): RequiredForce? = requiredForces().let { forces -> forces.lastOrNull { it.marked } ?: forces.find { it.coefficient == 0.33 } }

/** Отрезки пути с разным составом; null — у станций неизвестны километры или они не по ходу поезда. */
fun RouteEntry.trainStretches(): List<TrainStretch>? {
    val km = listOf(startKm() ?: return null) + trainChanges.map { LineStations.kmOf(it.place) ?: return null } + (endKm() ?: return null)
    val even = isEven() ?: return null
    if (km.zipWithNext().any { (from, to) -> if (even) to < from else to > from }) return null
    return compositions().mapIndexed { i, train -> TrainStretch(train, km[i], km[i + 1]) }
}

/** Строка следования и поезд, который отправился отсюда; null — состав не менялся. */
data class JourneyRow(val stop: Stop, val train: RouteEntry? = null)

/** Следование для таблицы. Норму по участкам она считает от станции к станции, поэтому при изменении
 *  состава в ней нужны и начало пути, и конец, и сама станция изменения. */
fun RouteEntry.journeyWithChanges(): List<JourneyRow> {
    val rows = journeyRows().map { JourneyRow(it) }.toMutableList()
    if (trainChanges.isEmpty()) return rows
    fun km(row: JourneyRow) = row.stop.place.takeIf { !LineStations.isEntrySignal(it) }?.let { LineStations.kmOf(it) }
    fun isAt(row: JourneyRow, place: String) = row.stop.place.trim() == place.trim() || km(row) != null && km(row) == LineStations.kmOf(place)
    if (fromStation.isNotBlank() && rows.firstOrNull { km(it) != null }?.let { isAt(it, fromStation) } != true) rows.add(0, JourneyRow(Stop(fromStation)))
    if (toStation.isNotBlank() && rows.lastOrNull { km(it) != null }?.let { isAt(it, toStation) } != true) rows.add(JourneyRow(Stop(toStation)))
    if (rows.isEmpty()) rows.add(JourneyRow(Stop()))
    val trains = compositions()
    rows[0] = JourneyRow(rows[0].stop, trains[0])
    val even = isEven() != false
    var from = 0
    trainChanges.forEachIndexed { i, change ->
        val found = (from until rows.size).firstOrNull { change.place.isNotBlank() && isAt(rows[it], change.place) }
        val at = found ?: run {
            val own = LineStations.kmOf(change.place)
            val next = (from + 1 until rows.size).firstOrNull { row -> own != null && LineStations.kmOf(rows[row].stop.place)?.let { if (even) it > own else it < own } == true } ?: rows.size
            rows.add(next, JourneyRow(Stop(change.place)))
            next
        }
        rows[at] = JourneyRow(rows[at].stop, trains[i + 1])
        from = at
    }
    return rows
}
