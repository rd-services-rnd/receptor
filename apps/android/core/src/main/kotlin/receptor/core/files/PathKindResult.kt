package receptor.core.files

sealed interface PathKindResult {
    data class Answered(val kind: PathKind) : PathKindResult
    data object Unanswered : PathKindResult
}
