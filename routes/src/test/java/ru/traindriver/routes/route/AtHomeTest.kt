package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class AtHomeTest {
    private val trip = RouteEntry(id = 1, dateMillis = 1_767_258_000_000L, toStation = "Чита 1")

    @Test
    fun stationDecidesUntilMarkedByHand() {
        assertEquals(true, RouteWorkbook.endsAtHome(trip))
        assertEquals(false, RouteWorkbook.endsAtHome(trip.copy(atHome = false)))
        val byKm = trip.copy(byStations = false, toKm = "6195")
        assertEquals(false, RouteWorkbook.endsAtHome(byKm))
        assertEquals(true, RouteWorkbook.endsAtHome(byKm.copy(atHome = true)))
        assertEquals(true, RouteWorkbook.endsAtHome(byKm.copy(passengerTrips = listOf(PassengerTrip(to = "Чита 1")))))
    }

    @Test
    fun comesBackFromTheTable() {
        fun read(e: RouteEntry) = RouteWorkbookReader.entry(RouteWorkbook.cells(e), 1, e.dateMillis).atHome
        assertEquals(null, read(trip))
        assertEquals(false, read(trip.copy(atHome = false)))
        assertEquals(true, read(trip.copy(byStations = false, toKm = "6195", atHome = true)))
    }
}
