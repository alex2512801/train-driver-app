package ru.traindriver.routes.route

/** Правила набора на общей цифровой клавиатуре: цифры всегда дописываются в конец поля. */
object KeypadInput {

    /** Новый текст поля или null, если цифра не подходит.
     *  [startOver] — на поле только что перешли: первая цифра заменяет старое значение.
     *  Для часов и минут ([maxValue]) однозначное число дополняется нулём: 7 -> 07. */
    fun append(text: String, digit: String, maxLength: Int, maxValue: Int?, startOver: Boolean): String? {
        val base = if (startOver) "" else text
        if (base.length >= maxLength) return null
        val candidate = base + digit
        if (maxValue == null) return candidate
        val number = candidate.toIntOrNull() ?: return null
        if (number > maxValue) return null
        return if (candidate.length < maxLength && number * 10 > maxValue) candidate.padStart(maxLength, '0') else candidate
    }

    /** Начало "1614/" в номере двух электровозов "1614/1743": набирают то, что после черты. */
    fun beforeSlash(text: String): String = text.take(text.lastIndexOf('/') + 1)

    /** Скорость пробы набирают подряд: 5560 — "55/60"; одна скорость остаётся как есть: 60, 100. */
    fun range(digits: String): String =
        if (digits.length <= 2 || digits.startsWith("1") && digits.length == 3) digits else "${digits.take(2)}/${digits.drop(2)}"

    /** Черта ставится одна и только после номера. */
    fun slash(text: String): String = if (text.isEmpty() || '/' in text) text else "$text/"
}
