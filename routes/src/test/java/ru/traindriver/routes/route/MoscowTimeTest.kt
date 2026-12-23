package ru.traindriver.routes.route

import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MoscowTimeTest {
    private val phoneZone = TimeZone.getDefault()

    // 24.12.2026 03:00 в Чите = 23.12.2026 21:00 в Москве
    private val nightInChita = 1_798_048_800_000L

    @Before
    fun phoneInChita() = TimeZone.setDefault(TimeZone.getTimeZone("Asia/Chita"))

    @After
    fun restoreZone() = TimeZone.setDefault(phoneZone)

    @Test
    fun dateIsMoscowOnPhoneInChita() {
        assertEquals("23.12.2026 21:00", MoscowTime.format("dd.MM.yyyy HH:mm").format(nightInChita))
        assertEquals("24.12.2026", MoscowTime.format("dd.MM.yyyy").format(MoscowTime.shiftDays(nightInChita, 1)))
    }

    @Test
    fun printoutDateIsMoscow() {
        val text = RouteEntry(id = 1, dateMillis = nightInChita).printoutHeader("", "", "")
        assertTrue(text.contains("Дата 23.12.2026"))
    }
}
