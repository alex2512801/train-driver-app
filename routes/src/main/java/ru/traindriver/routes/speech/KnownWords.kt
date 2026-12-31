package ru.traindriver.routes.speech

/** Слова, которые здесь говорят, из фраз [phrases]. Любое другое слово получает штраф и потому выбирается,
 *  только если услышано очень ясно; пустой список — слова любые. Премия за знакомые почти нулевая: с большой
 *  распознаватель глотает куски фразы. */
class KnownWords(phrases: Collection<String>, private val penalty: Float = PENALTY, private val bonus: Float = BONUS) {
    private val whole = phrases.flatMapTo(HashSet()) { it.lowercase().split(' ') }
    private val beginnings = whole.flatMapTo(HashSet()) { word -> (1..word.length).map { word.take(it) } }

    /** Начало слова, которое сейчас складывается; null — слово уже незнакомое, штраф за него дан. */
    class State internal constructor(internal val word: String?)

    val start = State("")

    fun step(state: State, piece: String): Pair<State, Float> {
        if (whole.isEmpty()) return state to 0f
        val next = piece.startsWith(WordPieces.START)
        val ended = if (next) finish(state) else 0f
        val before = if (next) "" else state.word ?: return state to 0f
        val word = before + piece.removePrefix("${WordPieces.START}")
        return if (word.isEmpty() || word in beginnings) State(word) to ended + bonus else UNKNOWN to ended - penalty
    }

    /** Слово оборвано: "предуп" — тоже незнакомое. */
    fun finish(state: State): Float = if (state.word.isNullOrEmpty() || state.word in whole) 0f else -penalty

    private companion object {
        const val PENALTY = 6f
        const val BONUS = 0.7f
        val UNKNOWN = State(null)
    }
}
