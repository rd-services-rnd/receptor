package receptor.core.activity

object ActivityPaging {
    const val LINES_PER_PAGE = 100
    const val ROWS_PER_READ = 600

    fun hasMoreRows(rowsRead: Int, rowLimit: Int): Boolean = rowsRead >= rowLimit

    fun offersEarlier(matchingLines: Int, shownLines: Int, hasMoreRows: Boolean): Boolean = matchingLines > shownLines || hasMoreRows

    fun nextShownLines(shownLines: Int): Int = shownLines + LINES_PER_PAGE

    fun nextRowLimit(matchingLines: Int, nextShownLines: Int, rowLimit: Int): Int =
        if (nextShownLines > matchingLines) rowLimit + ROWS_PER_READ else rowLimit
}
