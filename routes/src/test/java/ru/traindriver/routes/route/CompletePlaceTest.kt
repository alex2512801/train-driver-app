package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class CompletePlaceTest {
    @Test
    fun placeIsTypedToTheEnd() {
        for (place in listOf("6234", "Хилок", "чита 1", "вх Новая", "Ага")) assertEquals(place, true, LineStations.isComplete(place))
        for (place in listOf("", "623", "Хило", "Чита", "62345", "6234 пк 5", "Раз-д 7")) assertEquals(place, false, LineStations.isComplete(place))
        for (name in LineStations.NAMES) assertEquals(name, true, LineStations.isComplete(name))
    }
}
