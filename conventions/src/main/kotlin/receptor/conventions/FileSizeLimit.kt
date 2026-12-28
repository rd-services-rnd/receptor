package receptor.conventions

object FileSizeLimit {
    const val MAX_NON_BLANK_LINES = 400

    fun listOversized(files: List<SourceFile>): List<SourceFile> = files.filter { it.nonBlankLineCount > MAX_NON_BLANK_LINES }
}
