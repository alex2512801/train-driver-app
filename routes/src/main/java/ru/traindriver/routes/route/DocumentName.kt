package ru.traindriver.routes.route

/** Имя файла документа, под которым его отправляют: "ВУ-45 24.12 Ч-Ш 1" — документ, день явки, откуда и куда
 *  первыми буквами; номер — только если снимков такого документа за поездку несколько. */
object DocumentName {
    fun of(kind: String, trip: RouteEntry, number: Int, count: Int): String {
        val way = listOf(trip.fromStation, trip.toStation).map(::short).filter { it.isNotEmpty() }.joinToString("-")
        return listOfNotNull(kind, MoscowTime.format("dd.MM").format(trip.dateMillis), way.ifEmpty { null }, "$number".takeIf { count > 1 }).joinToString(" ")
    }

    /** "Чита 1" — "Ч"; километр — как есть. */
    private fun short(place: String): String =
        if (LineStations.isKm(place)) place.filter { it.isDigit() }.take(KM_DIGITS) else place.firstOrNull { it.isLetter() }?.uppercase() ?: ""

    private const val KM_DIGITS = 4
}
