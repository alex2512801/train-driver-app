package ru.traindriver.routes.speech

/** Кусочки слов, из которых словарь складывает текст: файл tokens.txt, в строке кусочек и его номер. */
class WordPieces(lines: List<String>) {
    private val pieces = lines.filter { it.isNotEmpty() }.map { it.substringBeforeLast(' ') }

    fun text(tokens: List<Int>): String = tokens.filter { it >= SPECIAL }.joinToString("") { pieces[it] }.replace(START, ' ').trim()

    operator fun get(token: Int): String = pieces[token]

    companion object {
        /** Пустой, конец фразы и неизвестный. */
        const val SPECIAL = 3
        const val START = '▁'
    }
}
