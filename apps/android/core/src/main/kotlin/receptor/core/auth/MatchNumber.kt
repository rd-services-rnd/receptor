package receptor.core.auth

import kotlinx.serialization.Serializable
import receptor.core.Ids

@Serializable
class MatchNumber private constructor(val answer: String, val choices: List<String>) {

    init {
        require(answer in choices && choices.distinct().size == CHOICE_COUNT && choices.all(::isShowable))
    }

    fun isAnswer(picked: String): Boolean = picked == answer

    companion object {
        const val CHOICE_COUNT = 3
        private const val SMALLEST = 10
        private const val SPAN = 90
        private val SHOWABLE = Regex("[1-9][0-9]")

        fun isShowable(number: String): Boolean = SHOWABLE.matches(number)

        fun build(ids: Ids): MatchNumber {
            val picked = LinkedHashSet<Int>()
            while (picked.size < CHOICE_COUNT) picked += SMALLEST + ids.below(SPAN)
            val answer = picked.first()
            val shuffled = picked.toMutableList()
            for (i in shuffled.indices.reversed()) {
                val j = ids.below(i + 1)
                shuffled[i] = shuffled[j].also { shuffled[j] = shuffled[i] }
            }
            return MatchNumber(answer.toString(), shuffled.map(Int::toString))
        }
    }
}
