package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceListTest {
    @Test
    fun ownAndAlreadyRecordedValuesStayInList() {
        assertEquals(
            listOf("БИЛ-УТ", "БИЛ-В", "КПД-3", "старый"),
            ChoiceList.merge(listOf("БИЛ-УТ", "БИЛ-В"), listOf("КПД-3", "БИЛ-В"), "старый")
        )
        assertEquals(listOf("БИЛ-УТ"), ChoiceList.merge(listOf("БИЛ-УТ"), emptyList(), ""))
    }
}
