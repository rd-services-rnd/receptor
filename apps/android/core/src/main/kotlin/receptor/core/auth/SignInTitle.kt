package receptor.core.auth

object SignInTitle {
    fun build(clientName: String, phoneName: String? = null): String =
        if (phoneName == null) "Connect $clientName to this phone?" else "Add $phoneName to $clientName?"
}
