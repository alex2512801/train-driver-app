package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceListTest {
    // Эталон — столбцы "Январь", "Сентябрь", "Октябрь", "Декабрь" листа "Данные".
    @Test
    fun cardsFollowMonthLikeInWorkbook() {
        fun check(month: Int, expected: String) = assertEquals(expected.split(" "), ChoiceList.cardsForMonth(month))
        check(1, "ЕС10 ЕС11 ЕС12 ЕС13 ЕСС0 ЕСС1 ЕСС2 ЕСС3")
        check(9, "ЕС90 ЕС91 ЕС92 ЕС93 ЕС80 ЕС81 ЕС82 ЕС83")
        check(10, "ЕСА0 ЕСА1 ЕСА2 ЕСА3 ЕС90 ЕС91 ЕС92 ЕС93")
        check(12, "ЕСС0 ЕСС1 ЕСС2 ЕСС3 ЕСВ0 ЕСВ1 ЕСВ2 ЕСВ3")
    }

    @Test
    fun ownAndAlreadyRecordedValuesStayInList() {
        assertEquals(
            listOf("БИЛ-УТ", "БИЛ-В", "КПД-3", "старый"),
            ChoiceList.merge(listOf("БИЛ-УТ", "БИЛ-В"), listOf("КПД-3", "БИЛ-В"), "старый")
        )
        assertEquals(listOf("БИЛ-УТ"), ChoiceList.merge(listOf("БИЛ-УТ"), emptyList(), ""))
    }
}
