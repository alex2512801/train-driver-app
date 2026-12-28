package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeypadInputTest {
    private fun type(digits: String, maxLength: Int, maxValue: Int? = null, old: String = ""): String {
        var text = old
        var startOver = old.isNotEmpty()
        for (d in digits) {
            text = KeypadInput.append(text, d.toString(), maxLength, maxValue, startOver) ?: text
            startOver = false
        }
        return text
    }

    @Test
    fun firstDigitReplacesOldValue() = assertEquals("1505", type("1505", 5, old = "394"))

    @Test
    fun hoursAndMinutes() {
        assertEquals("07", type("7", 2, 23))
        assertEquals("23", type("23", 2, 23))
        assertEquals("2", type("29", 2, 23))
        assertEquals("08", type("8", 2, 59))
        assertEquals("05", type("05", 2, 59))
    }

    @Test
    fun extraDigitIsIgnored() = assertNull(KeypadInput.append("9630", "1", 4, null, false))

    @Test
    fun twoLocomotiveNumbers() {
        assertEquals("1676/", KeypadInput.slash("1676"))
        assertEquals("1676/", KeypadInput.slash("1676/"))
        assertEquals("", KeypadInput.slash(""))
        assertEquals("1676/", KeypadInput.beforeSlash("1676/1592"))
        assertEquals("", KeypadInput.beforeSlash("1676"))
    }
}
