package ru.traindriver.routes.route

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Норма часов по месяцам — лист "Данные", производственный календарь. */
object MonthNorm {
    private const val YEAR = 2026
    private val HOURS = listOf(120, 152, 168, 175, 151, 167, 184, 168, 176, 176, 159, 176)

    /** null для года, которого в таблице нет. */
    fun minutes(dateMillis: Long): Int? {
        val (year, month) = MoscowTime.format("yyyy M").format(dateMillis).split(" ").map { it.toInt() }
        return if (year == YEAR) HOURS[month - 1] * 60 else null
    }
}

/** Участковая скорость и часы, которые в маршрутном листе учитываются отдельно. */
object TripTime {
    private const val DAY = 24 * 60
    private const val NIGHT_START = 16 * 60

    /** Технический ход: километры ÷ (время от первого отправления до последнего прибытия − стоянки). */
    fun technicalSpeed(entry: RouteEntry): Double? {
        val km = abs((entry.startKm() ?: return null) - (entry.endKm() ?: return null))
        val departure = entry.firstDeparture() ?: return null
        val arrival = entry.lastArrival() ?: return null
        val moving = (WorkTime.between(departure, arrival) ?: return null) - entry.idleMinutes()
        return if (km > 0 && moving > 0) km / (moving / 60.0) else null
    }

    fun totalMinutes(entry: RouteEntry): Int? {
        val parts = listOfNotNull(entry.workMinutes(), entry.passengerMinutes())
        return if (parts.isEmpty()) null else parts.sum()
    }

    /** Ночные: 16:00-24:00 по Москве (22:00-6:00 в Чите), вместе со следованием пассажиром. */
    fun nightMinutes(entry: RouteEntry): Int =
        night(entry.yavka, entry.sdachaFinal) + if (entry.passengerLeg) night(entry.passYavka, entry.passSdacha) else 0

    private fun night(start: String, end: String): Int {
        val from = WorkTime.toMinutes(start) ?: return 0
        val to = from + (WorkTime.between(start, end) ?: return 0)
        return (0..1).sumOf { day -> max(0, min(to, (day + 1) * DAY) - max(from, day * DAY + NIGHT_START)) }
    }

    /** Тяжеловесный или длинносоставный. */
    fun isHeavyOrLong(entry: RouteEntry): Boolean {
        val even = entry.isEven() ?: return false
        val brutto = entry.bruttoT.toIntOrNull() ?: 0
        val length = entry.condLength.toIntOrNull() ?: 0
        return if (even) brutto > 6099 || length > 71 else brutto > 5799 || length > 85
    }

    fun isReserve(entry: RouteEntry): Boolean =
        entry.trainNumber.toIntOrNull()?.let { it in 4001..4998 || it in 8002..8998 } ?: false

    enum class Shoulder(val label: String) { OVER_250("свыше 250 км"), OVER_350("свыше 350 км") }

    /** Удлинённое плечо. Чита 1 - Гыршелун и Карымская - Гыршелун чуть короче порога, но в
     *  маршрутном листе засчитываются. */
    fun shoulder(entry: RouteEntry): Shoulder? {
        val from = entry.startKm() ?: return null
        val to = entry.endKm() ?: return null
        val gyrshelun = LineStations.kmOf("Гыршелун")
        val km = abs(from - to)
        return when {
            km > 349 || (from == LineStations.KM_KARYMSKAYA && to == gyrshelun) -> Shoulder.OVER_350
            km > 249 || (from == LineStations.KM_CHITA_1 && to == gyrshelun) -> Shoulder.OVER_250
            else -> null
        }
    }
}
