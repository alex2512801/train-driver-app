package ru.traindriver.routes.route

/** Поиск поездок: номер поезда или электровоза — с первых цифр, помощник и станция — по части слова,
 *  дата — "12.05". Несколько слов через пробел должны подойти все. */
object TripSearch {
    /** Сначала последние: чаще ищут, когда ездили в прошлый раз. */
    fun find(routes: List<RouteEntry>, query: String): List<RouteEntry> {
        val words = plain(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return routes.sortedWith(WholeTrip.ORDER).reversed().filter { route -> words.all { matches(route, it) } }
    }

    private fun matches(e: RouteEntry, word: String): Boolean {
        if (word.all { it.isDigit() }) return numbers(e).any { it.startsWith(word) }
        if (DATE.matches(word)) return MoscowTime.format("dd.MM.yyyy").format(e.dateMillis).startsWith(word)
        return texts(e).any { word in plain(it) }
    }

    private fun numbers(e: RouteEntry): List<String> = listOf(e.trainNumber) + e.trainChanges.map { it.trainNumber } + e.passengerTrips.map { it.trainNumber } +
        (listOf(e.locoNumber) + e.tractionLegs.flatMap { leg -> leg.locomotives.map { it.number } }).flatMap { it.split('/') }

    private fun texts(e: RouteEntry): List<String> = listOf(e.locoSeries, e.assistantDriver) +
        (listOf(e.fromStation, e.toStation) + e.stops.map { it.place } + e.passengerTrips.flatMap { listOf(it.from, it.to) }).map { LineStations.label(it) }

    private fun plain(text: String) = text.trim().lowercase().replace('ё', 'е')

    private val DATE = Regex("\\d{1,2}\\.[\\d.]*")
}
