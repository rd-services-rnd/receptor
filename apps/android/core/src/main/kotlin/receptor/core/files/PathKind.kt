package receptor.core.files

enum class PathKind {
    FILE,
    FOLDER,
    MISSING,
    OTHER,
    ;

    val isShareable: Boolean get() = this == FILE || this == FOLDER
}
