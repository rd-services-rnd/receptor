package app.receptor.broker.connection

import receptor.core.Exit
import receptor.core.socket.SocketPlaces
import receptor.core.wire.Frame
import receptor.core.wire.Wire

internal object CommandLimit {
    const val COMMANDS_PER_APP = 16
    const val HELLO_TIMEOUT_MS = 10_000L
    const val REFUSED_EVENT = "Refused a command over the app's limit"

    val places = SocketPlaces(COMMANDS_PER_APP)

    val busyAnswer: ByteArray = listOf(
        Frame(Frame.ERR, d = "receptor: too many commands are running at once; try again when one ends\n"),
        Frame(Frame.EXIT, c = Exit.RETRY_LATER),
    ).joinToString("") { Wire.encode(it) + "\n" }.toByteArray()
}
