package receptor.core.auth

sealed interface SignInTarget {
    data object NewAgent : SignInTarget

    data class Replace(val connectionId: String) : SignInTarget
}
