package receptor.core.activity

data class ActivityBody(val content: Content, val offersEarlier: Boolean) {
    enum class Content { EMPTY, NOTHING_MATCHES, LINES }

    companion object {
        fun decide(allLines: Int, matchingLines: Int, shownLines: Int, hasMoreRows: Boolean): ActivityBody {
            val content = when {
                allLines == 0 -> Content.EMPTY
                matchingLines == 0 -> Content.NOTHING_MATCHES
                else -> Content.LINES
            }
            return ActivityBody(content, ActivityPaging.offersEarlier(matchingLines, shownLines, hasMoreRows))
        }
    }
}
