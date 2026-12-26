package ru.traindriver.routes.route

import android.content.Context
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Таблица норм (лист "Нормы эл. эн."): серия, нагрузка на ось, участок, с рекуперацией или без.
 *  [newer] — нормы, которые машинист загрузил сам: с какого месяца ("2027-01") действуют и какие. */
class EnergyNormTable private constructor(private val rows: Map<String, Map<Int, List<Double?>>>, private val newer: Map<String, EnergyNormTable> = emptyMap()) {

    val hasNewer: Boolean get() = newer.isNotEmpty()

    /** Нормы, которые действуют в этом месяце. */
    fun on(month: String): EnergyNormTable = newer.filterKeys { it <= month }.maxByOrNull { it.key }?.value ?: this

    fun withNewer(newer: Map<String, EnergyNormTable>) = EnergyNormTable(rows, newer)

    val series: Set<String> get() = rows.keys

    fun loads(series: String): List<Int> = rows[series]?.keys?.sorted().orEmpty()

    /** Эти нормы, а для серий, которых тут нет, — нормы из [old]. */
    fun orElse(old: EnergyNormTable) = EnergyNormTable(old.rows + rows)

    class Difference(val series: String, val load: Int, val section: Int, val withRegen: Boolean, val old: Double?, val new: Double?)

    /** Чем эти нормы отличаются от [old]. */
    fun differences(old: EnergyNormTable): List<Difference> = (old.series + series).flatMap { name ->
        (old.loads(name) + loads(name)).distinct().sorted().flatMap { load ->
            (0 until EnergySection.NAMES.size * 2).mapNotNull { i ->
                val (section, regen) = i / 2 + 1 to (i % 2 == 0)
                val (was, now) = old.coefficient(name, load, section, regen) to coefficient(name, load, section, regen)
                if (sameNorm(was, now)) null else Difference(name, load, section, regen, was, now)
            }
        }
    }

    /** Обратно в текст, который читает [parse]. */
    fun toText(): String = rows.entries.joinToString("") { (name, loads) ->
        "@$name\n" + loads.entries.joinToString("") { (load, norms) -> "$load;${norms.joinToString(";") { it?.toString() ?: "" }}\n" }
    }

    fun coefficient(series: String, axleLoad: Int, section: Int, withRegen: Boolean): Double? =
        rows[tableSeries(series)]?.get(axleLoad)?.getOrNull((section - 1) * 2 + if (withRegen) 0 else 1)

    fun hasSeries(series: String): Boolean = tableSeries(series) in rows

    /** Серии, для которых своей таблицы нет, считаются по таблице такой же по силе. */
    private fun tableSeries(series: String): String = when (series) {
        "ВЛ80с (1)", "ВЛ80т" -> "ВЛ80р (1)"
        "ВЛ80с (1,5)" -> "ВЛ80р (1,5)"
        else -> series
    }

    companion object {
        /** Серии, у которых есть своя таблица. */
        val SERIES = listOf("3ЭС5К", "2ЭС5К", "ВЛ85", "ВЛ80р (1)", "ВЛ80р (1,5)")

        private var builtIn: EnergyNormTable? = null

        /** Нормы программы вместе с загруженными в "Базе данных". */
        fun load(context: Context): EnergyNormTable {
            val own = builtIn ?: parse(context.assets.open("energy_norms.csv").use { it.reader(Charsets.UTF_8).readText() }).also { builtIn = it }
            return own.withNewer(NormStore.all(context).associate { it.month to it.table })
        }

        /** Excel хранит 112,84 как 112,83999…: такая разница — не новая норма. */
        fun sameNorm(one: Double?, other: Double?): Boolean = one == other || (one != null && other != null && abs(one - other) < 0.0005)

        fun of(rows: Map<String, Map<Int, List<Double?>>>) = EnergyNormTable(rows)

        fun parse(text: String): EnergyNormTable {
            val rows = mutableMapOf<String, MutableMap<Int, List<Double?>>>()
            var current: MutableMap<Int, List<Double?>>? = null
            for (line in text.lineSequence()) {
                if (line.isBlank() || line.startsWith("#")) continue
                if (line.startsWith("@")) {
                    current = rows.getOrPut(line.drop(1)) { mutableMapOf() }
                    continue
                }
                val cells = line.split(";")
                current?.put(cells[0].toInt(), cells.drop(1).map { it.toDoubleOrNull() })
            }
            return EnergyNormTable(rows)
        }
    }
}

/** Энергоучастки из таблицы норм (Чита1-ПЗВ, ПЗВ-Чита1, ...). Поездка внутри участка считается
 *  по его норме. */
object EnergySection {
    private const val KM_GYRSHELUN = 5951
    private const val KM_MOGZON = 6054
    private const val KM_LESNAYA = 6139
    private const val KM_KADALA = 6185
    private const val KM_OLOVYANNAYA = 6442
    private const val KM_SHILKA = 6445

    val NAMES = listOf(
        "Чита 1 - ПЗВ", "ПЗВ - Чита 1", "ПЗВ - Хилок", "Хилок - ПЗВ", "Хилок - Могзон", "Могзон - Хилок",
        "Чита 1 - Хилок", "Хилок - Чита 1", "Карымская - Хилок", "Хилок - Карымская", "Карымская - Гыршелун",
        "Гыршелун - Карымская", "Чита 1 - Гыршелун", "Гыршелун - Чита 1", "Могзон - Лесная", "Карымская - Могзон",
        "Могзон - Карымская", "Чита 1 - Могзон", "Могзон - Чита 1", "Карымская - Кадала", "Кадала - Карымская",
        "Оловянная - Чита 1", "Чита 1 - Оловянная", "Оловянная - Кадала", "Кадала - Оловянная", "Борзя - Чита 1",
        "Чита 1 - Борзя", "Оловянная - Карымская", "Карымская - Оловянная", "Карымская - Чита 1", "Чита 1 - Карымская",
        "Шилка - Чита 1", "Чита 1 - Шилка", "Чернышевск - Чита 1", "Чита 1 - Чернышевск", "Шилка - Карымская",
        "Карымская - Шилка", "Чернышевск - Карымская", "Карымская - Чернышевск"
    )

    /** Номер участка в таблице норм; null, если такого участка в ней нет. */
    fun find(fromKm: Int, toKm: Int, branch: String?): Int? {
        if (fromKm == toKm) return null
        val even = toKm > fromKm
        val west = min(fromKm, toKm)
        val east = max(fromKm, toKm)
        fun pick(odd: Int, evenNumber: Int) = if (even) evenNumber else odd

        if (branch == LineStations.BRANCH_EAST && east > LineStations.KM_CHERNYSHEVSK) return null
        if (east > LineStations.KM_KARYMSKAYA) {
            val fromKarymskaya = west >= LineStations.KM_KARYMSKAYA
            return when (branch) {
                LineStations.BRANCH_SOUTH -> when {
                    east > KM_OLOVYANNAYA -> if (west >= LineStations.KM_CHITA_1) pick(26, 27) else null
                    fromKarymskaya -> pick(28, 29)
                    west >= LineStations.KM_CHITA_1 -> pick(22, 23)
                    west >= KM_KADALA -> pick(24, 25)
                    else -> null
                }
                LineStations.BRANCH_EAST -> when {
                    west < LineStations.KM_CHITA_1 -> null
                    east > KM_SHILKA -> if (fromKarymskaya) pick(38, 39) else pick(34, 35)
                    else -> if (fromKarymskaya) pick(36, 37) else pick(32, 33)
                }
                else -> null
            }
        }
        val beyondChita = east > LineStations.KM_CHITA_1
        return when {
            west >= LineStations.KM_CHITA_1 -> pick(30, 31)
            west >= KM_KADALA -> if (beyondChita) pick(20, 21) else pick(18, 19)
            west >= KM_MOGZON -> when {
                beyondChita -> pick(16, 17)
                else -> pick(18, if (east <= KM_LESNAYA) 15 else 19)
            }
            east <= KM_MOGZON && west >= LineStations.KM_KHILOK -> pick(6, 5)
            west >= KM_GYRSHELUN -> if (beyondChita) pick(11, 12) else pick(13, 14)
            west >= LineStations.KM_KHILOK -> if (beyondChita) pick(9, 10) else pick(7, 8)
            east <= LineStations.KM_KHILOK -> pick(4, 3)
            beyondChita -> null
            else -> pick(1, 2)
        }
    }
}

/** Норма, факт и экономия по поездке — столбцы "Норма"/"Факт"/"+/-" маршрутного листа. */
data class EnergyResult(
    val norm: Double?,
    /** Из чего сложилась норма: название и величина. */
    val parts: List<Pair<String, Double>>,
    /** Почему нормы нет; null, если она посчитана. */
    val problem: String?,
    val traction: Double?,
    val regen: Double,
    val fact: Double?,
    /** Экономия (плюс) или пережог (минус). */
    val saving: Double?
)

object EnergyNorm {
    private const val PER_RESTRICTION = 0.15
    private const val PER_MANEUVER_HOUR = 0.5
    private const val PER_IDLE_HOUR = 0.3
    private const val PER_START_AND_1000_T = 0.1
    private const val RESERVE_PER_KM = 0.075

    /** Норма берётся та, что действует в месяце поездки. */
    fun calculate(entry: RouteEntry, norms: EnergyNormTable): EnergyResult {
        val table = norms.on(MonthSplit.mainMonth(entry))
        val anyWrong = (entry.tractionMeters + entry.regenMeters).any { it.isWrong }
        val traction = sum(entry.tractionMeters, entry.meterDivisor)?.takeIf { !anyWrong }
        // Неисправный счётчик рекуперации не вычитается, и норма берётся "без РТ".
        val regen = if (entry.regenMetersOk && !anyWrong) sum(entry.regenMeters, entry.meterDivisor) ?: 0.0 else 0.0
        val fact = traction?.minus(regen)

        val parts = mutableListOf<Pair<String, Double>>()
        val problem = fillParts(entry, table, regen > 0, parts)
        val norm = if (problem == null) parts.sumOf { it.second } else null
        val saving = if (norm != null && fact != null && entry.tractionMetersOk) norm - fact else null
        return EnergyResult(norm, parts, problem, traction, regen, fact, saving)
    }

    private fun sum(meters: List<EnergyMeter>, divisor: Double): Double? =
        meters.mapNotNull { it.difference }.takeIf { it.isNotEmpty() }?.let { it.sum() / divisor }

    private fun fillParts(entry: RouteEntry, table: EnergyNormTable, withRegen: Boolean, parts: MutableList<Pair<String, Double>>): String? {
        val from = entry.startKm() ?: return "не указано, откуда ехали (или у станции неизвестен километр)"
        val to = entry.endKm() ?: return "не указано, куда ехали (или у станции неизвестен километр)"
        val km = abs(from - to)
        val maneuverHours = entry.maneuverMinutes() / 60.0
        if (entry.trainChanges.isNotEmpty()) return fillChangedParts(entry, table, withRegen, parts)
        if (entry.isReserveForNorm()) {
            parts.add("резервом: $km км × ${number(RESERVE_PER_KM, 3)}" to km * RESERVE_PER_KM)
            parts.add("манёвры ${WorkTime.format(entry.maneuverMinutes())}" to maneuverHours * PER_MANEUVER_HOUR)
            return null
        }
        if (entry.locoSeries.isBlank()) return "не выбрана серия электровоза"
        if (!table.hasSeries(entry.locoSeries)) return "для серии ${entry.locoSeries} в таблице норм ничего нет"
        val brutto = entry.bruttoT.toIntOrNull()?.takeIf { it > 0 } ?: return "не указан вес брутто"
        val axles = entry.axles.toIntOrNull()?.takeIf { it > 0 } ?: return "не указано число осей"
        val section = section(entry, from, to).let { it.first ?: return it.second }
        val load = round(brutto.toDouble() / axles)
        val rtLabel = if (withRegen) "с РТ" else "без РТ"
        val coefficient = table.coefficient(entry.locoSeries, load, section, withRegen)
            ?: return "в таблице норм нет значения: ${EnergySection.NAMES[section - 1]}, $load т на ось, $rtLabel"

        parts.add(
            "${EnergySection.NAMES[section - 1]}, $load т на ось, $rtLabel: ${number(coefficient)} × $km км × $brutto т" to
                coefficient * km * brutto / 1_000_000
        )
        addExtras(entry, parts)
        return null
    }

    /** Номер участка в таблице норм или почему его нет. */
    private fun section(entry: RouteEntry, from: Int, to: Int): Pair<Int?, String?> {
        if (from == to) return null to "«откуда» и «куда» совпадают"
        val branch = entry.lineBranch()
        if (max(from, to) > LineStations.KM_KARYMSKAYA && branch == null) return null to "не выбрана ветка после Карымской: Юг или Восток"
        return EnergySection.find(from, to, branch)?.let { it to null } ?: (null to "такого участка в таблице норм нет")
    }

    /** Состав в пути менялся: как и в маршрутном листе, расход считается по отрезкам — у каждого свой вес
     *  и своя нагрузка на ось, а участок таблицы норм один на всю поездку. */
    private fun fillChangedParts(entry: RouteEntry, table: EnergyNormTable, withRegen: Boolean, parts: MutableList<Pair<String, Double>>): String? {
        if (entry.startKm() == entry.endKm()) return "«откуда» и «куда» совпадают"
        val stretches = entry.trainStretches() ?: return "проверьте станции изменения состава: они должны быть по ходу поезда, между «откуда» и «куда»"
        val places = listOf(if (entry.byStations) entry.fromStation else entry.fromKm) + entry.trainChanges.map { it.place } + (if (entry.byStations) entry.toStation else entry.toKm)
        val rtLabel = if (withRegen) "с РТ" else "без РТ"
        stretches.forEachIndexed { i, stretch ->
            val name = "${LineStations.label(places[i])} - ${LineStations.label(places[i + 1])}"
            val train = stretch.train
            if (train.isReserveForNorm()) {
                parts.add("$name, резервом: ${stretch.km} км × ${number(RESERVE_PER_KM, 3)}" to stretch.km * RESERVE_PER_KM)
                return@forEachIndexed
            }
            if (entry.locoSeries.isBlank()) return "не выбрана серия электровоза"
            if (!table.hasSeries(entry.locoSeries)) return "для серии ${entry.locoSeries} в таблице норм ничего нет"
            val brutto = train.bruttoT.toIntOrNull()?.takeIf { it > 0 } ?: return "не указан вес брутто"
            val axles = train.axles.toIntOrNull()?.takeIf { it > 0 } ?: return "не указано число осей"
            val section = section(entry, stretches.first().fromKm, stretches.last().toKm).let { it.first ?: return it.second }
            val load = round(brutto.toDouble() / axles)
            val coefficient = table.coefficient(entry.locoSeries, load, section, withRegen)
                ?: return "в таблице норм нет значения: ${EnergySection.NAMES[section - 1]}, $load т на ось, $rtLabel"
            parts.add("$name (участок ${EnergySection.NAMES[section - 1]}), $load т на ось, $rtLabel: ${number(coefficient)} × ${stretch.km} км × $brutto т" to
                coefficient * stretch.km * brutto / 1_000_000)
        }
        addExtras(entry, parts)
        return null
    }

    private fun addExtras(entry: RouteEntry, parts: MutableList<Pair<String, Double>>) {
        val restrictions = entry.speedRestrictions.count { it.place.isNotBlank() }
        val side = entry.stops.count { it.sideTrack }
        parts.add("ограничения скорости: $restrictions" to restrictions * PER_RESTRICTION)
        parts.add("приём на боковой: $side" to side * PER_RESTRICTION)
        parts.add("манёвры ${WorkTime.format(entry.maneuverMinutes())}" to entry.maneuverMinutes() / 60.0 * PER_MANEUVER_HOUR)
        val starts = entry.stops.count { it.idleMinutes() != null }
        parts.add("взятие с места: $starts" to starts * round((entry.bruttoT.toIntOrNull() ?: 0) / 1000.0) * PER_START_AND_1000_T)
        parts.add("простой ${WorkTime.format(entry.idleMinutes())}" to entry.idleMinutes() / 60.0 * PER_IDLE_HOUR)
    }

    /** "Экономия 2,50" / "Пережог 1,20"; null, если сравнить нечего. */
    fun savingText(result: EnergyResult): String? = result.saving?.let {
        if (it >= 0) "Экономия: ${number(it)}" else "Пережог: ${number(-it)}"
    }

    private fun round(value: Double): Int = floor(value + 0.5).toInt()

    fun number(value: Double, digits: Int = 2): String = String.format(java.util.Locale.ROOT, "%.${digits}f", value).replace('.', ',')
}
