package ru.traindriver.routes.route

/** Фамилия с инициалами в обычном виде: "ИВАНОВ И.И." и "иванов ии" -> "Иванов И. И.". */
object PersonName {
    fun format(raw: String): String {
        if (raw.any { it.isDigit() }) return raw.trim()
        val words = raw.trim().split(Regex("[\\s.]+")).filter { it.isNotEmpty() }
        return words.flatMapIndexed { index, word ->
            when {
                word.length == 1 -> listOf(word.uppercase() + ".")
                index == words.lastIndex && index > 0 && word.length == 2 -> word.uppercase().map { "$it." }
                else -> listOf(word.split("-").joinToString("-") { part -> part.lowercase().replaceFirstChar { it.uppercase() } })
            }
        }.joinToString(" ")
    }
}
