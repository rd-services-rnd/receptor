package receptor.core.connect

enum class SignInPlace {
    THIS_PHONE,
    COMPUTER,
    UNKNOWN,
    ;

    companion object {
        fun find(client: ConnectClient, isOnComputer: Boolean): SignInPlace = when {
            !isOnComputer -> THIS_PHONE
            client.opensOnPhone || client.steps is ClientSteps.Command -> COMPUTER
            else -> UNKNOWN
        }
    }
}
